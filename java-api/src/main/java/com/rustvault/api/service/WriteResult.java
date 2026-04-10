package com.rustvault.api.service;

import java.util.List;

public record WriteResult(String key, List<String> replicaNodes, long timestamp) {}

