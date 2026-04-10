package com.rustvault.api.web;

import java.util.List;

public record PutValueResponse(String key, List<String> replicaNodes, long timestamp) {}

