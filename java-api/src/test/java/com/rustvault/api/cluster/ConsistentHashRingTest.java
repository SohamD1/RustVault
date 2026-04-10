package com.rustvault.api.cluster;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class ConsistentHashRingTest {

    @Test
    void routeReturnsUniquePhysicalNodesForReplication() {
        ConsistentHashRing ring = new ConsistentHashRing(
            List.of(
                new ClusterNode("node-a", "127.0.0.1", 7001),
                new ClusterNode("node-b", "127.0.0.1", 7002),
                new ClusterNode("node-c", "127.0.0.1", 7003)
            ),
            128
        );

        List<ClusterNode> routed = ring.route("user:123", 2);

        assertThat(routed).hasSize(2);
        assertThat(routed.stream().map(ClusterNode::id).distinct()).hasSize(2);
    }
}

