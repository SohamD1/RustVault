package com.rustvault.api.web;

public record GetValueResponse(String key, String value, String nodeId, long timestamp) {}

