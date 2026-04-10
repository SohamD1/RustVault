package com.rustvault.api.cluster;

public record WriteAck(String nodeId, long timestamp, boolean success) {}

