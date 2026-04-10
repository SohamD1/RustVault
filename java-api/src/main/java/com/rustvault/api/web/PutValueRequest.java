package com.rustvault.api.web;

import jakarta.validation.constraints.NotBlank;

public class PutValueRequest {
    @NotBlank
    private String value;

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }
}

