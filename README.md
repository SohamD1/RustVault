# RustVault

RustVault is a mini DynamoDB-inspired distributed key-value store with:

- A Rust storage engine that persists data with a WAL, memtable, SSTables, and background compaction.
- A Java Spring Boot API that exposes REST endpoints, partitions keys with consistent hashing, replicates writes with RF=2, and performs read failover across 3 storage nodes.

## Layout

- `proto/kv.proto`: shared gRPC contract.
- `rust-engine/`: Rust storage node with WAL, memtable, SSTable flush/search, compaction, and gRPC.
- `java-api/`: Spring Boot REST API, gRPC clients, partition ring, health checks, CLI, and load test harness.

## Core Flow

1. A client sends `PUT /kv/{key}` to the Java API.
2. The API hashes the key onto a consistent hash ring and selects the primary plus one replica.
3. Java forwards the write to the Rust storage nodes over gRPC.
4. Each Rust node appends to its WAL, updates the memtable, and flushes to an SSTable when the memtable threshold is exceeded.
5. Reads check the primary first and automatically fail over to replicas when a node is unhealthy.

## Local Development

### Rust storage nodes

Each node is configured through environment variables:

- `RUSTVAULT_NODE_ID=node-a`
- `RUSTVAULT_ADDR=127.0.0.1:7001`
- `RUSTVAULT_DATA_DIR=./data/node-a`
- `RUSTVAULT_MEMTABLE_LIMIT_BYTES=4194304`

### Java API

The Java service reads cluster topology from `java-api/src/main/resources/application.yml`.
For containerized runs, the node host and port values can be overridden with `RUSTVAULT_NODE_*_{HOST,PORT}` environment variables.

### Suggested run order

1. Start three Rust nodes on ports `7001`, `7002`, and `7003`.
2. Start the Spring Boot API on port `8080`.
3. Use the REST API, the interactive CLI, or the load test runner.

### Docker Compose

You can also run the full 3-node cluster plus API with:

```bash
docker compose up --build
```

## REST Endpoints

- `PUT /kv/{key}` with `{"value":"..."}`.
- `GET /kv/{key}`.
- `DELETE /kv/{key}`.
- `GET /kv?prefix=user:&limit=100`.

## Benchmarking

The Java project includes:

- `InteractiveCli` for manual testing.
- `LoadTestRunner` for 10K PUT/GET benchmark runs with configurable concurrency.

Suggested load test entrypoint after the cluster is running:

```bash
gradle runLoadTest --args="http://localhost:8080 10000 64"
```
