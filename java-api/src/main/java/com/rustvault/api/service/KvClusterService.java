package com.rustvault.api.service;

import com.rustvault.api.cluster.NodeRegistry;
import com.rustvault.api.cluster.StorageNodeClient;
import com.rustvault.api.cluster.StoredValue;
import com.rustvault.api.config.ClusterProperties;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class KvClusterService {
    private static final Logger log = LoggerFactory.getLogger(KvClusterService.class);

    private final NodeRegistry nodeRegistry;
    private final ClusterProperties properties;

    public KvClusterService(NodeRegistry nodeRegistry, ClusterProperties properties) {
        this.nodeRegistry = nodeRegistry;
        this.properties = properties;
    }

    public WriteResult put(String key, String value) {
        return replicateWrite(key, client -> client.put(key, value.getBytes(StandardCharsets.UTF_8)));
    }

    public void delete(String key) {
        replicateWrite(key, client -> client.delete(key));
    }

    public GetResult get(String key) {
        boolean successfulRead = false;
        boolean sawReadError = false;

        for (StorageNodeClient client : prioritizedClients(key)) {
            try {
                var maybeValue = client.get(key);
                successfulRead = true;
                if (maybeValue.isPresent()) {
                    StoredValue value = maybeValue.get();
                    return new GetResult(
                        value.key(),
                        new String(value.value(), StandardCharsets.UTF_8),
                        value.nodeId(),
                        value.timestamp()
                    );
                }
            } catch (RuntimeException exception) {
                sawReadError = true;
                log.warn("read failed on {} for key {}: {}", client.node().id(), key, exception.getMessage());
            }
        }

        if (!successfulRead && sawReadError) {
            throw new StorageUnavailableException("Unable to read key " + key + " from any replica");
        }

        throw new KeyNotFoundException(key);
    }

    public List<GetResult> scan(String prefix, Integer requestedLimit) {
        int effectiveLimit = requestedLimit == null || requestedLimit <= 0
            ? properties.getDefaultScanLimit()
            : requestedLimit;

        Map<String, GetResult> merged = new LinkedHashMap<>();
        boolean successfulScan = false;
        boolean sawScanError = false;
        List<StorageNodeClient> healthyClients = nodeRegistry.allClients().stream()
            .filter(client -> nodeRegistry.isHealthy(client.node().id()))
            .toList();
        List<StorageNodeClient> scanClients = healthyClients.isEmpty()
            ? List.copyOf(nodeRegistry.allClients())
            : healthyClients;

        for (StorageNodeClient client : scanClients) {
            try {
                List<StoredValue> scanResults = client.scan(prefix, effectiveLimit);
                successfulScan = true;
                for (StoredValue value : scanResults) {
                    GetResult candidate = new GetResult(
                        value.key(),
                        new String(value.value(), StandardCharsets.UTF_8),
                        value.nodeId(),
                        value.timestamp()
                    );
                    merged.compute(value.key(), (ignored, current) -> {
                        if (current == null || candidate.timestamp() > current.timestamp()) {
                            return candidate;
                        }
                        return current;
                    });
                }
            } catch (RuntimeException exception) {
                sawScanError = true;
                log.warn("scan failed on {}: {}", client.node().id(), exception.getMessage());
            }
        }

        if (!successfulScan && sawScanError) {
            throw new StorageUnavailableException("Unable to scan prefix " + prefix + " from any node");
        }

        return merged.values().stream()
            .sorted(Comparator.comparing(GetResult::key))
            .limit(effectiveLimit)
            .toList();
    }

    private WriteResult replicateWrite(String key, WriteOperation operation) {
        int requiredReplicas = Math.min(properties.getReplicationFactor(), nodeRegistry.nodeCount());
        List<String> acknowledgements = new ArrayList<>();
        long latestTimestamp = 0;

        for (StorageNodeClient client : prioritizedClients(key)) {
            if (acknowledgements.size() >= requiredReplicas) {
                break;
            }

            try {
                var ack = operation.apply(client);
                if (ack.success()) {
                    acknowledgements.add(client.node().id());
                    latestTimestamp = Math.max(latestTimestamp, ack.timestamp());
                }
            } catch (RuntimeException exception) {
                log.warn("write failed on {} for key {}: {}", client.node().id(), key, exception.getMessage());
            }
        }

        if (acknowledgements.size() < requiredReplicas) {
            throw new StorageUnavailableException(
                "Unable to satisfy replication factor " + requiredReplicas + " for key " + key
            );
        }

        return new WriteResult(key, acknowledgements, latestTimestamp);
    }

    private List<StorageNodeClient> prioritizedClients(String key) {
        List<StorageNodeClient> ordered = nodeRegistry.orderedClientsForKey(key);
        List<StorageNodeClient> healthy = new ArrayList<>();
        List<StorageNodeClient> unhealthy = new ArrayList<>();

        for (StorageNodeClient client : ordered) {
            if (nodeRegistry.isHealthy(client.node().id())) {
                healthy.add(client);
            } else {
                unhealthy.add(client);
            }
        }

        healthy.addAll(unhealthy);
        return healthy;
    }

    @FunctionalInterface
    private interface WriteOperation {
        com.rustvault.api.cluster.WriteAck apply(StorageNodeClient client);
    }
}
