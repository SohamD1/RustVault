package com.rustvault.api.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "rustvault.cluster")
public class ClusterProperties {
    private int replicationFactor = 2;
    private int virtualNodes = 128;
    private int requestTimeoutMillis = 500;
    private int defaultScanLimit = 100;
    private int healthCheckIntervalMillis = 2000;
    private List<Node> nodes = new ArrayList<>();

    public int getReplicationFactor() {
        return replicationFactor;
    }

    public void setReplicationFactor(int replicationFactor) {
        this.replicationFactor = replicationFactor;
    }

    public int getVirtualNodes() {
        return virtualNodes;
    }

    public void setVirtualNodes(int virtualNodes) {
        this.virtualNodes = virtualNodes;
    }

    public int getRequestTimeoutMillis() {
        return requestTimeoutMillis;
    }

    public void setRequestTimeoutMillis(int requestTimeoutMillis) {
        this.requestTimeoutMillis = requestTimeoutMillis;
    }

    public int getDefaultScanLimit() {
        return defaultScanLimit;
    }

    public void setDefaultScanLimit(int defaultScanLimit) {
        this.defaultScanLimit = defaultScanLimit;
    }

    public int getHealthCheckIntervalMillis() {
        return healthCheckIntervalMillis;
    }

    public void setHealthCheckIntervalMillis(int healthCheckIntervalMillis) {
        this.healthCheckIntervalMillis = healthCheckIntervalMillis;
    }

    public List<Node> getNodes() {
        return nodes;
    }

    public void setNodes(List<Node> nodes) {
        this.nodes = nodes;
    }

    public static class Node {
        private String id;
        private String host;
        private int port;

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }
    }
}

