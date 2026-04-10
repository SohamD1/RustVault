package com.rustvault.api.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rustvault.api.cluster.ClusterNode;
import com.rustvault.api.cluster.NodeHealth;
import com.rustvault.api.cluster.NodeRegistry;
import com.rustvault.api.cluster.StorageNodeClient;
import com.rustvault.api.cluster.StoredValue;
import com.rustvault.api.cluster.WriteAck;
import com.rustvault.api.config.ClusterProperties;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class KvClusterServiceTest {

    @Test
    void writeReplicatesToTwoNodes() {
        ClusterProperties properties = clusterProperties();
        Map<String, FakeStorageNodeClient> clients = new HashMap<>();
        NodeRegistry registry = new NodeRegistry(properties, node -> {
            FakeStorageNodeClient client = new FakeStorageNodeClient(node);
            clients.put(node.id(), client);
            return client;
        });
        KvClusterService service = new KvClusterService(registry, properties);

        WriteResult result = service.put("user:123", "value-123");

        assertThat(result.replicaNodes()).hasSize(2);
        assertThat(result.replicaNodes())
            .allSatisfy(nodeId -> assertThat(clients.get(nodeId).contains("user:123")).isTrue());
    }

    @Test
    void readFailsOverToReplicaWhenPrimaryIsUnhealthy() {
        ClusterProperties properties = clusterProperties();
        Map<String, FakeStorageNodeClient> clients = new HashMap<>();
        NodeRegistry registry = new NodeRegistry(properties, node -> {
            FakeStorageNodeClient client = new FakeStorageNodeClient(node);
            clients.put(node.id(), client);
            return client;
        });
        KvClusterService service = new KvClusterService(registry, properties);

        List<StorageNodeClient> orderedClients = registry.orderedClientsForKey("user:456");
        FakeStorageNodeClient primary = clients.get(orderedClients.get(0).node().id());
        FakeStorageNodeClient replica = clients.get(orderedClients.get(1).node().id());

        primary.failReads = true;
        registry.markHealthy(primary.node().id(), false);
        replica.put("user:456", "replica-value".getBytes(StandardCharsets.UTF_8));

        GetResult result = service.get("user:456");

        assertThat(result.value()).isEqualTo("replica-value");
        assertThat(result.nodeId()).isEqualTo(replica.node().id());
    }

    @Test
    void readReturnsUnavailableWhenNoReplicaCanBeRead() {
        ClusterProperties properties = clusterProperties();
        Map<String, FakeStorageNodeClient> clients = new HashMap<>();
        NodeRegistry registry = new NodeRegistry(properties, node -> {
            FakeStorageNodeClient client = new FakeStorageNodeClient(node);
            client.failReads = true;
            clients.put(node.id(), client);
            return client;
        });
        KvClusterService service = new KvClusterService(registry, properties);

        assertThatThrownBy(() -> service.get("user:999"))
            .isInstanceOf(StorageUnavailableException.class)
            .hasMessageContaining("Unable to read key");
    }

    private ClusterProperties clusterProperties() {
        ClusterProperties properties = new ClusterProperties();
        properties.setReplicationFactor(2);
        properties.setVirtualNodes(64);
        properties.setNodes(new ArrayList<>());

        properties.getNodes().add(node("node-a", 7001));
        properties.getNodes().add(node("node-b", 7002));
        properties.getNodes().add(node("node-c", 7003));
        return properties;
    }

    private ClusterProperties.Node node(String id, int port) {
        ClusterProperties.Node node = new ClusterProperties.Node();
        node.setId(id);
        node.setHost("127.0.0.1");
        node.setPort(port);
        return node;
    }

    private static class FakeStorageNodeClient implements StorageNodeClient {
        private final ClusterNode node;
        private final Map<String, StoredValue> values = new HashMap<>();
        private long counter = 1;
        private boolean failReads;
        private boolean failScans;

        private FakeStorageNodeClient(ClusterNode node) {
            this.node = node;
        }

        @Override
        public ClusterNode node() {
            return node;
        }

        @Override
        public Optional<StoredValue> get(String key) {
            if (failReads) {
                throw new IllegalStateException("primary down");
            }
            return Optional.ofNullable(values.get(key));
        }

        @Override
        public WriteAck put(String key, byte[] value) {
            values.put(key, new StoredValue(key, value, counter++, node.id()));
            return new WriteAck(node.id(), counter, true);
        }

        @Override
        public WriteAck delete(String key) {
            values.remove(key);
            return new WriteAck(node.id(), counter++, true);
        }

        @Override
        public List<StoredValue> scan(String prefix, int limit) {
            if (failScans) {
                throw new IllegalStateException("scan unavailable");
            }
            return values.values().stream()
                .filter(value -> value.key().startsWith(prefix))
                .limit(limit)
                .toList();
        }

        @Override
        public NodeHealth health() {
            return new NodeHealth(true, 0, values.size());
        }

        @Override
        public void close() {}

        private boolean contains(String key) {
            return values.containsKey(key);
        }
    }
}
