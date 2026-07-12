package com.glag.gmaildashboard.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String frontendUrl,
        Google google,
        String tokenEncryptionSecret
) {
    public record Google(String clientId, String clientSecret, String redirectUri) {
    }
}
