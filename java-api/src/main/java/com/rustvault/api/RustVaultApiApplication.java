package com.rustvault.api;

import com.rustvault.api.config.ClusterProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(ClusterProperties.class)
public class RustVaultApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(RustVaultApiApplication.class, args);
    }
}

