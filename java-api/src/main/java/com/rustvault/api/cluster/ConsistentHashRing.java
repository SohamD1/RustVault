package com.rustvault.api.cluster;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.zip.CRC32;

public class ConsistentHashRing {
    private final NavigableMap<Long, ClusterNode> ring = new TreeMap<>();

    public ConsistentHashRing(Collection<ClusterNode> nodes, int virtualNodes) {
        for (ClusterNode node : nodes) {
            add(node, virtualNodes);
        }
    }

    public List<ClusterNode> route(String key, int replicaCount) {
        if (ring.isEmpty() || replicaCount <= 0) {
            return List.of();
        }

        LinkedHashMap<String, ClusterNode> selected = new LinkedHashMap<>();
        long keyHash = hash(key);

        for (ClusterNode node : ring.tailMap(keyHash, true).values()) {
            selected.putIfAbsent(node.id(), node);
            if (selected.size() >= replicaCount) {
                return new ArrayList<>(selected.values());
            }
        }

        for (ClusterNode node : ring.values()) {
            selected.putIfAbsent(node.id(), node);
            if (selected.size() >= replicaCount) {
                break;
            }
        }

        return new ArrayList<>(selected.values());
    }

    private void add(ClusterNode node, int virtualNodes) {
        for (int i = 0; i < virtualNodes; i++) {
            ring.put(hash(node.id() + "#" + i), node);
        }
    }

    private long hash(String input) {
        CRC32 crc32 = new CRC32();
        crc32.update(input.getBytes(StandardCharsets.UTF_8));
        return crc32.getValue();
    }
}

