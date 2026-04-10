package com.rustvault.api.cluster;

import com.rustvault.kv.DeleteRequest;
import com.rustvault.kv.GetRequest;
import com.rustvault.kv.HealthRequest;
import com.rustvault.kv.KeyValue;
import com.rustvault.kv.KeyValueStoreGrpc;
import com.rustvault.kv.PutRequest;
import com.rustvault.kv.ScanRequest;
import com.google.protobuf.ByteString;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class GrpcStorageNodeClient implements StorageNodeClient {
    private final ClusterNode node;
    private final ManagedChannel channel;
    private final int requestTimeoutMillis;

    public GrpcStorageNodeClient(ClusterNode node, int requestTimeoutMillis) {
        this.node = node;
        this.requestTimeoutMillis = requestTimeoutMillis;
        this.channel = ManagedChannelBuilder.forAddress(node.host(), node.port())
            .usePlaintext()
            .build();
    }

    @Override
    public ClusterNode node() {
        return node;
    }

    @Override
    public Optional<StoredValue> get(String key) {
        var response = stub().get(GetRequest.newBuilder().setKey(key).build());
        if (!response.getFound() || response.getDeleted()) {
            return Optional.empty();
        }

        return Optional.of(new StoredValue(
            key,
            response.getValue().toByteArray(),
            response.getTimestamp(),
            response.getNodeId()
        ));
    }

    @Override
    public WriteAck put(String key, byte[] value) {
        var response = stub().put(PutRequest.newBuilder()
            .setKey(key)
            .setValue(ByteString.copyFrom(value))
            .build());
        return new WriteAck(response.getNodeId(), response.getTimestamp(), response.getSuccess());
    }

    @Override
    public WriteAck delete(String key) {
        var response = stub().delete(DeleteRequest.newBuilder().setKey(key).build());
        return new WriteAck(response.getNodeId(), response.getTimestamp(), response.getSuccess());
    }

    @Override
    public List<StoredValue> scan(String prefix, int limit) {
        return stub().scan(ScanRequest.newBuilder().setPrefix(prefix).setLimit(limit).build())
            .getEntriesList()
            .stream()
            .map(this::toStoredValue)
            .toList();
    }

    @Override
    public NodeHealth health() {
        var response = stub().health(HealthRequest.newBuilder().build());
        return new NodeHealth(response.getHealthy(), response.getSstableCount(), response.getMemtableEntries());
    }

    @Override
    public void close() {
        channel.shutdownNow();
    }

    private StoredValue toStoredValue(KeyValue value) {
        return new StoredValue(
            value.getKey(),
            value.getValue().toByteArray(),
            value.getTimestamp(),
            value.getNodeId()
        );
    }

    private KeyValueStoreGrpc.KeyValueStoreBlockingStub stub() {
        return KeyValueStoreGrpc.newBlockingStub(channel)
            .withDeadlineAfter(requestTimeoutMillis, TimeUnit.MILLISECONDS);
    }
}

