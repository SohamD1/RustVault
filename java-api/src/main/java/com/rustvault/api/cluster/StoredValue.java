package com.rustvault.api.cluster;

public record StoredValue(String key, byte[] value, long timestamp, String nodeId) {}

