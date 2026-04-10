package com.rustvault.api.cluster;

import java.util.List;
import java.util.Optional;

public interface StorageNodeClient extends AutoCloseable {
    ClusterNode node();

    Optional<StoredValue> get(String key);

    WriteAck put(String key, byte[] value);

    WriteAck delete(String key);

    List<StoredValue> scan(String prefix, int limit);

    NodeHealth health();

    @Override
    void close();
}

