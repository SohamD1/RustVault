FROM rust:1.85-bookworm AS builder
WORKDIR /workspace/rust-engine

COPY proto /workspace/proto
COPY rust-engine/Cargo.toml rust-engine/build.rs ./
COPY rust-engine/src ./src

RUN cargo build --release

FROM debian:bookworm-slim
WORKDIR /app
COPY --from=builder /workspace/rust-engine/target/release/rustvault-engine /usr/local/bin/rustvault-engine

ENV RUSTVAULT_NODE_ID=node-a
ENV RUSTVAULT_ADDR=0.0.0.0:7001
ENV RUSTVAULT_DATA_DIR=/data
ENV RUSTVAULT_MEMTABLE_LIMIT_BYTES=4194304

EXPOSE 7001
CMD ["rustvault-engine"]
