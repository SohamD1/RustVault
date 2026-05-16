package com.rustvault.api.cluster;

import com.rustvault.api.config.ClusterProperties;
import jakarta.annotation.PreDestroy;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class NodeRegistry {
    private final List<ClusterNode> nodes;
    private final ConsistentHashRing ring;
    private final Map<String, StorageNodeClient> clients;
    private final Map<String, Boolean> healthStatus;

    @Autowired
    public NodeRegistry(ClusterProperties properties) {
        this(
            properties,
            node -> new GrpcStorageNodeClient(node, properties.getRequestTimeoutMillis())
        );
    }

    public NodeRegistry(ClusterProperties properties, NodeClientFactory clientFactory) {
        this.nodes = properties.getNodes().stream()
            .map(node -> new ClusterNode(node.getId(), node.getHost(), node.getPort()))
            .toList();
        this.ring = new ConsistentHashRing(nodes, properties.getVirtualNodes());
        this.clients = new LinkedHashMap<>();
        this.healthStatus = new ConcurrentHashMap<>();

        for (ClusterNode node : nodes) {
            clients.put(node.id(), clientFactory.create(node));
            healthStatus.put(node.id(), true);
        }
    }

    public List<StorageNodeClient> orderedClientsForKey(String key) {
        return ring.route(key, nodes.size()).stream()
            .map(node -> clients.get(node.id()))
            .toList();
    }

    public Collection<StorageNodeClient> allClients() {
        return clients.values();
    }

    public int nodeCount() {
        return nodes.size();
    }

    public boolean isHealthy(String nodeId) {
        return healthStatus.getOrDefault(nodeId, false);
    }

    public void markHealthy(String nodeId, boolean healthy) {
        healthStatus.put(nodeId, healthy);
    }

    @PreDestroy
    public void shutdown() {
        clients.values().forEach(StorageNodeClient::close);
    }
}
