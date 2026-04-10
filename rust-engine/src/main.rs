use rustvault_engine::kv::key_value_store_server::{KeyValueStore, KeyValueStoreServer};
use rustvault_engine::kv::{
    DeleteRequest, GetRequest, GetResponse, HealthRequest, HealthResponse, MutateResponse,
    PutRequest, ScanRequest, ScanResponse,
};
use rustvault_engine::storage::StorageEngine;
use std::env;
use std::net::SocketAddr;
use std::path::PathBuf;
use std::time::Duration;
use tonic::{transport::Server, Request, Response, Status};
use tracing::{error, info};

#[derive(Clone)]
struct KvNodeService {
    store: StorageEngine,
}

#[tonic::async_trait]
impl KeyValueStore for KvNodeService {
    async fn get(&self, request: Request<GetRequest>) -> Result<Response<GetResponse>, Status> {
        let key = request.into_inner().key;
        if key.trim().is_empty() {
            return Err(Status::invalid_argument("key must not be blank"));
        }

        let maybe_record = self
            .store
            .get(&key)
            .await
            .map_err(|err| Status::internal(err.to_string()))?;

        let response = match maybe_record {
            Some(record) => {
                let deleted = record.value.is_none();
                let value = record.value.unwrap_or_default();
                GetResponse {
                    found: !deleted,
                    value,
                    deleted,
                    timestamp: record.timestamp,
                    node_id: self.store.node_id.clone(),
                }
            }
            None => GetResponse {
                found: false,
                value: Vec::new(),
                deleted: false,
                timestamp: 0,
                node_id: self.store.node_id.clone(),
            },
        };

        Ok(Response::new(response))
    }

    async fn put(&self, request: Request<PutRequest>) -> Result<Response<MutateResponse>, Status> {
        let payload = request.into_inner();
        if payload.key.trim().is_empty() {
            return Err(Status::invalid_argument("key must not be blank"));
        }

        let record = self
            .store
            .put(payload.key, payload.value)
            .await
            .map_err(|err| Status::internal(err.to_string()))?;

        Ok(Response::new(MutateResponse {
            success: true,
            node_id: self.store.node_id.clone(),
            timestamp: record.timestamp,
            error: String::new(),
        }))
    }

    async fn delete(
        &self,
        request: Request<DeleteRequest>,
    ) -> Result<Response<MutateResponse>, Status> {
        let payload = request.into_inner();
        if payload.key.trim().is_empty() {
            return Err(Status::invalid_argument("key must not be blank"));
        }

        let record = self
            .store
            .delete(payload.key)
            .await
            .map_err(|err| Status::internal(err.to_string()))?;

        Ok(Response::new(MutateResponse {
            success: true,
            node_id: self.store.node_id.clone(),
            timestamp: record.timestamp,
            error: String::new(),
        }))
    }

    async fn scan(&self, request: Request<ScanRequest>) -> Result<Response<ScanResponse>, Status> {
        let payload = request.into_inner();
        let entries = self
            .store
            .scan_prefix(&payload.prefix, payload.limit as usize)
            .await
            .map_err(|err| Status::internal(err.to_string()))?;

        Ok(Response::new(ScanResponse {
            entries: entries
                .into_iter()
                .filter_map(|record| {
                    record.value.map(|value| rustvault_engine::kv::KeyValue {
                        key: record.key,
                        value,
                        timestamp: record.timestamp,
                        node_id: self.store.node_id.clone(),
                    })
                })
                .collect(),
            node_id: self.store.node_id.clone(),
        }))
    }

    async fn health(
        &self,
        _request: Request<HealthRequest>,
    ) -> Result<Response<HealthResponse>, Status> {
        let stats = self.store.stats().await;
        Ok(Response::new(HealthResponse {
            healthy: true,
            node_id: self.store.node_id.clone(),
            sstable_count: stats.sstable_count as u64,
            memtable_entries: stats.memtable_entries as u64,
        }))
    }
}

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    tracing_subscriber::fmt()
        .with_env_filter(
            tracing_subscriber::EnvFilter::try_from_default_env()
                .unwrap_or_else(|_| "rustvault_engine=info".into()),
        )
        .init();

    let node_id = env::var("RUSTVAULT_NODE_ID").unwrap_or_else(|_| "node-a".to_string());
    let addr = env::var("RUSTVAULT_ADDR").unwrap_or_else(|_| "127.0.0.1:7001".to_string());
    let data_dir = env::var("RUSTVAULT_DATA_DIR").unwrap_or_else(|_| "./data/node-a".to_string());
    let memtable_limit_bytes = env::var("RUSTVAULT_MEMTABLE_LIMIT_BYTES")
        .ok()
        .and_then(|value| value.parse::<usize>().ok())
        .unwrap_or(4 * 1024 * 1024);

    let socket_addr: SocketAddr = addr.parse()?;
    let store = StorageEngine::open(node_id.clone(), PathBuf::from(data_dir), memtable_limit_bytes)?;

    let compaction_store = store.clone();
    tokio::spawn(async move {
        let mut interval = tokio::time::interval(Duration::from_secs(15));
        loop {
            interval.tick().await;
            if let Err(err) = compaction_store.compact_once().await {
                error!("compaction cycle failed: {err}");
            }
        }
    });

    let flush_store = store.clone();
    tokio::spawn(async move {
        let mut interval = tokio::time::interval(Duration::from_secs(5));
        loop {
            interval.tick().await;
            if let Err(err) = flush_store.force_flush().await {
                error!("flush cycle failed: {err}");
            }
        }
    });

    info!("starting storage node {} on {}", node_id, socket_addr);
    Server::builder()
        .add_service(KeyValueStoreServer::new(KvNodeService { store }))
        .serve(socket_addr)
        .await?;

    Ok(())
}
