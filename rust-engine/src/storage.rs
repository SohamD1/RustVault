use anyhow::{Context, Result};
use base64::{engine::general_purpose::STANDARD, Engine as _};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;
use std::fs::{self, File, OpenOptions};
use std::io::{BufRead, BufReader, BufWriter, Write};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::{SystemTime, UNIX_EPOCH};
use tokio::sync::RwLock;

#[derive(Clone, Debug)]
pub struct Record {
    pub key: String,
    pub value: Option<Vec<u8>>,
    pub timestamp: u64,
}

#[derive(Clone, Debug)]
pub struct StorageStats {
    pub memtable_entries: usize,
    pub sstable_count: usize,
}

#[derive(Debug, Serialize, Deserialize)]
struct DiskRecord {
    key: String,
    value_b64: Option<String>,
    timestamp: u64,
}

impl From<Record> for DiskRecord {
    fn from(value: Record) -> Self {
        Self {
            key: value.key,
            value_b64: value.value.map(|bytes| STANDARD.encode(bytes)),
            timestamp: value.timestamp,
        }
    }
}

impl TryFrom<DiskRecord> for Record {
    type Error = anyhow::Error;

    fn try_from(value: DiskRecord) -> Result<Self, Self::Error> {
        let decoded = match value.value_b64 {
            Some(raw) => Some(STANDARD.decode(raw).context("failed to decode base64 payload")?),
            None => None,
        };

        Ok(Self {
            key: value.key,
            value: decoded,
            timestamp: value.timestamp,
        })
    }
}

struct StorageState {
    data_dir: PathBuf,
    wal_path: PathBuf,
    memtable: BTreeMap<String, Record>,
    memtable_bytes: usize,
    memtable_limit_bytes: usize,
    sstable_files: Vec<PathBuf>,
}

#[derive(Clone)]
pub struct StorageEngine {
    pub node_id: String,
    inner: Arc<RwLock<StorageState>>,
}

impl StorageEngine {
    pub fn open(
        node_id: impl Into<String>,
        data_dir: impl Into<PathBuf>,
        memtable_limit_bytes: usize,
    ) -> Result<Self> {
        let node_id = node_id.into();
        let data_dir = data_dir.into();
        fs::create_dir_all(&data_dir)
            .with_context(|| format!("failed to create data directory {}", data_dir.display()))?;

        let wal_path = data_dir.join("wal.log");
        if !wal_path.exists() {
            File::create(&wal_path)
                .with_context(|| format!("failed to create WAL {}", wal_path.display()))?;
        }

        let mut state = StorageState {
            data_dir,
            wal_path,
            memtable: BTreeMap::new(),
            memtable_bytes: 0,
            memtable_limit_bytes,
            sstable_files: Vec::new(),
        };

        state.sstable_files = discover_sstables(&state.data_dir)?;
        recover_from_wal(&mut state)?;

        Ok(Self {
            node_id,
            inner: Arc::new(RwLock::new(state)),
        })
    }

    pub async fn put(&self, key: String, value: Vec<u8>) -> Result<Record> {
        let record = Record {
            key,
            value: Some(value),
            timestamp: current_timestamp_millis(),
        };

        let mut state = self.inner.write().await;
        append_record(&state.wal_path, &record)?;
        apply_record(&mut state, record.clone());
        maybe_flush(&mut state)?;
        Ok(record)
    }

    pub async fn delete(&self, key: String) -> Result<Record> {
        let record = Record {
            key,
            value: None,
            timestamp: current_timestamp_millis(),
        };

        let mut state = self.inner.write().await;
        append_record(&state.wal_path, &record)?;
        apply_record(&mut state, record.clone());
        maybe_flush(&mut state)?;
        Ok(record)
    }

    pub async fn get(&self, key: &str) -> Result<Option<Record>> {
        let state = self.inner.read().await;
        if let Some(record) = state.memtable.get(key) {
            return Ok(Some(record.clone()));
        }

        for path in state.sstable_files.iter().rev() {
            if let Some(record) = lookup_record(path, key)? {
                return Ok(Some(record));
            }
        }

        Ok(None)
    }

    pub async fn scan_prefix(&self, prefix: &str, limit: usize) -> Result<Vec<Record>> {
        let state = self.inner.read().await;
        let mut merged: BTreeMap<String, Record> = BTreeMap::new();

        for (key, record) in state.memtable.range(prefix.to_string()..) {
            if !key.starts_with(prefix) {
                break;
            }
            merged.insert(key.clone(), record.clone());
        }

        for path in state.sstable_files.iter().rev() {
            for record in read_records(path)? {
                if !record.key.starts_with(prefix) {
                    continue;
                }

                let should_replace = merged
                    .get(&record.key)
                    .map(|existing| record.timestamp > existing.timestamp)
                    .unwrap_or(true);

                if should_replace {
                    merged.insert(record.key.clone(), record);
                }
            }
        }

        let effective_limit = if limit == 0 { 100 } else { limit };
        Ok(merged
            .into_values()
            .filter(|record| record.value.is_some())
            .take(effective_limit)
            .collect())
    }

    pub async fn force_flush(&self) -> Result<bool> {
        let mut state = self.inner.write().await;
        if state.memtable.is_empty() {
            return Ok(false);
        }

        flush_memtable(&mut state)?;
        Ok(true)
    }

    pub async fn compact_once(&self) -> Result<bool> {
        let mut state = self.inner.write().await;
        if state.sstable_files.len() < 2 {
            return Ok(false);
        }

        let first = state.sstable_files.remove(0);
        let second = state.sstable_files.remove(0);
        let mut merged: BTreeMap<String, Record> = BTreeMap::new();

        for path in [&first, &second] {
            for record in read_records(path)? {
                let should_replace = merged
                    .get(&record.key)
                    .map(|existing| record.timestamp > existing.timestamp)
                    .unwrap_or(true);

                if should_replace {
                    merged.insert(record.key.clone(), record);
                }
            }
        }

        let merged_name = compacted_name(&first);
        let merged_path = state.data_dir.join(merged_name);
        write_records(&merged_path, merged.values().cloned().collect())?;

        fs::remove_file(&first)
            .with_context(|| format!("failed to remove SSTable {}", first.display()))?;
        fs::remove_file(&second)
            .with_context(|| format!("failed to remove SSTable {}", second.display()))?;

        state.sstable_files.insert(0, merged_path);
        sort_sstable_files(&mut state.sstable_files);
        Ok(true)
    }

    pub async fn stats(&self) -> StorageStats {
        let state = self.inner.read().await;
        StorageStats {
            memtable_entries: state.memtable.len(),
            sstable_count: state.sstable_files.len(),
        }
    }
}

fn recover_from_wal(state: &mut StorageState) -> Result<()> {
    let file = File::open(&state.wal_path)
        .with_context(|| format!("failed to open WAL {}", state.wal_path.display()))?;
    let reader = BufReader::new(file);

    for line in reader.lines() {
        let line = line.context("failed to read WAL line")?;
        if line.trim().is_empty() {
            continue;
        }

        let disk_record: DiskRecord =
            serde_json::from_str(&line).context("failed to deserialize WAL entry")?;
        let record = Record::try_from(disk_record)?;
        apply_record(state, record);
    }

    Ok(())
}

fn apply_record(state: &mut StorageState, record: Record) {
    let size = record_size(&record);
    if let Some(previous) = state.memtable.insert(record.key.clone(), record) {
        state.memtable_bytes = state.memtable_bytes.saturating_sub(record_size(&previous));
    }
    state.memtable_bytes += size;
}

fn maybe_flush(state: &mut StorageState) -> Result<()> {
    if state.memtable_bytes < state.memtable_limit_bytes {
        return Ok(());
    }

    flush_memtable(state)
}

fn flush_memtable(state: &mut StorageState) -> Result<()> {
    if state.memtable.is_empty() {
        return Ok(());
    }

    let file_name = fresh_sstable_name();
    let path = state.data_dir.join(file_name);
    let snapshot: Vec<Record> = state.memtable.values().cloned().collect();
    write_records(&path, snapshot)?;

    state.sstable_files.push(path);
    sort_sstable_files(&mut state.sstable_files);
    state.memtable.clear();
    state.memtable_bytes = 0;
    File::create(&state.wal_path)
        .with_context(|| format!("failed to rotate WAL {}", state.wal_path.display()))?;
    Ok(())
}

fn append_record(wal_path: &Path, record: &Record) -> Result<()> {
    let disk_record = DiskRecord::from(record.clone());
    let payload = serde_json::to_string(&disk_record).context("failed to serialize WAL entry")?;
    let mut writer = OpenOptions::new()
        .create(true)
        .append(true)
        .open(wal_path)
        .with_context(|| format!("failed to open WAL {}", wal_path.display()))?;

    writer
        .write_all(payload.as_bytes())
        .context("failed to append WAL entry")?;
    writer.write_all(b"\n").context("failed to append WAL newline")?;
    writer.flush().context("failed to flush WAL")?;
    writer.sync_data().context("failed to fsync WAL")?;
    Ok(())
}

fn write_records(path: &Path, records: Vec<Record>) -> Result<()> {
    let file =
        File::create(path).with_context(|| format!("failed to create {}", path.display()))?;
    let mut writer = BufWriter::new(file);

    for record in records {
        let disk_record = DiskRecord::from(record);
        let payload =
            serde_json::to_string(&disk_record).context("failed to serialize SSTable record")?;
        writer
            .write_all(payload.as_bytes())
            .context("failed to write SSTable payload")?;
        writer
            .write_all(b"\n")
            .context("failed to write SSTable newline")?;
    }

    writer.flush().context("failed to flush SSTable writer")?;
    writer
        .get_ref()
        .sync_data()
        .context("failed to fsync SSTable file")?;
    Ok(())
}

fn lookup_record(path: &Path, key: &str) -> Result<Option<Record>> {
    let file = File::open(path).with_context(|| format!("failed to open {}", path.display()))?;
    let reader = BufReader::new(file);

    for line in reader.lines() {
        let line = line.context("failed to read SSTable line")?;
        if line.trim().is_empty() {
            continue;
        }

        let disk_record: DiskRecord =
            serde_json::from_str(&line).context("failed to parse SSTable record")?;
        if disk_record.key == key {
            return Ok(Some(Record::try_from(disk_record)?));
        }

        if disk_record.key.as_str() > key {
            break;
        }
    }

    Ok(None)
}

fn read_records(path: &Path) -> Result<Vec<Record>> {
    let file = File::open(path).with_context(|| format!("failed to open {}", path.display()))?;
    let reader = BufReader::new(file);
    let mut records = Vec::new();

    for line in reader.lines() {
        let line = line.context("failed to read SSTable line")?;
        if line.trim().is_empty() {
            continue;
        }

        let disk_record: DiskRecord =
            serde_json::from_str(&line).context("failed to parse SSTable record")?;
        records.push(Record::try_from(disk_record)?);
    }

    Ok(records)
}

fn discover_sstables(data_dir: &Path) -> Result<Vec<PathBuf>> {
    let mut files = Vec::new();
    for entry in fs::read_dir(data_dir)
        .with_context(|| format!("failed to read data directory {}", data_dir.display()))?
    {
        let entry = entry.context("failed to read directory entry")?;
        let path = entry.path();
        let is_sstable = path
            .file_name()
            .and_then(|name| name.to_str())
            .map(|name| name.starts_with("sst-") && name.ends_with(".jsonl"))
            .unwrap_or(false);

        if is_sstable {
            files.push(path);
        }
    }

    sort_sstable_files(&mut files);
    Ok(files)
}

fn sort_sstable_files(files: &mut Vec<PathBuf>) {
    files.sort_by(|left, right| {
        left.file_name()
            .and_then(|name| name.to_str())
            .unwrap_or_default()
            .cmp(
                right
                    .file_name()
                    .and_then(|name| name.to_str())
                    .unwrap_or_default(),
            )
    });
}

fn fresh_sstable_name() -> String {
    format!("sst-{:020}.jsonl", current_timestamp_millis())
}

fn compacted_name(first_path: &Path) -> String {
    let stem = first_path
        .file_stem()
        .and_then(|name| name.to_str())
        .unwrap_or("sst-compacted");
    format!("{stem}-c-{:020}.jsonl", current_timestamp_millis())
}

fn record_size(record: &Record) -> usize {
    let value_len = record.value.as_ref().map(|value| value.len()).unwrap_or_default();
    record.key.len() + value_len + std::mem::size_of::<u64>() + 1
}

fn current_timestamp_millis() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as u64
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_storage_dir() -> PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "rustvault-test-{}-{}",
            current_timestamp_millis(),
            std::process::id()
        ));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).expect("create temp storage dir");
        dir
    }

    #[tokio::test]
    async fn wal_recovery_rehydrates_memtable() {
        let dir = temp_storage_dir();
        let engine = StorageEngine::open("node-a", &dir, 1_024).expect("create engine");
        engine
            .put("alpha".to_string(), b"one".to_vec())
            .await
            .expect("write record");

        let reopened = StorageEngine::open("node-a", &dir, 1_024).expect("reopen engine");
        let value = reopened
            .get("alpha")
            .await
            .expect("read record")
            .expect("existing record");

        assert_eq!(value.value, Some(b"one".to_vec()));
    }

    #[tokio::test]
    async fn flush_promotes_memtable_to_sstable() {
        let dir = temp_storage_dir();
        let engine = StorageEngine::open("node-a", &dir, 1).expect("create engine");
        engine
            .put("alpha".to_string(), b"one".to_vec())
            .await
            .expect("write record");

        let stats = engine.stats().await;
        assert_eq!(stats.sstable_count, 1);
    }
}
