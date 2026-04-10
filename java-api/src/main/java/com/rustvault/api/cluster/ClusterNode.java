package com.rustvault.api.cluster;

public record ClusterNode(String id, String host, int port) {
    public String address() {
        return host + ":" + port;
    }
}

