package com.rustvault.api.cluster;

@FunctionalInterface
public interface NodeClientFactory {
    StorageNodeClient create(ClusterNode node);
}

