package com.rustvault.api.service;

import com.rustvault.api.cluster.NodeRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class HealthCheckScheduler {
    private static final Logger log = LoggerFactory.getLogger(HealthCheckScheduler.class);

    private final NodeRegistry nodeRegistry;

    public HealthCheckScheduler(NodeRegistry nodeRegistry) {
        this.nodeRegistry = nodeRegistry;
    }

    @Scheduled(fixedDelayString = "${rustvault.cluster.health-check-interval-millis:2000}")
    public void refreshHealth() {
        nodeRegistry.allClients().forEach(client -> {
            try {
                boolean healthy = client.health().healthy();
                nodeRegistry.markHealthy(client.node().id(), healthy);
            } catch (RuntimeException exception) {
                nodeRegistry.markHealthy(client.node().id(), false);
                log.warn("node {} failed health check: {}", client.node().id(), exception.getMessage());
            }
        });
    }
}

