package com.killerprotocol.matchmaking.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "security")
public record SecurityProperties(@DefaultValue CorsConfig cors) {

    public record CorsConfig(
            @DefaultValue({
                    "http://localhost:8082",
                    "http://localhost:3000",
                    "http://localhost:5173",
                    "http://localhost:5500",
                    "https://client.killerprotocol.com"})
            List<String> allowedOrigins) {
    }
}