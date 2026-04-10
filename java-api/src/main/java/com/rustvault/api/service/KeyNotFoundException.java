package com.rustvault.api.service;

public class KeyNotFoundException extends RuntimeException {
    public KeyNotFoundException(String key) {
        super("Key not found: " + key);
    }
}

