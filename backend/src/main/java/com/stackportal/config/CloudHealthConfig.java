package com.stackportal.config;

import java.net.URI;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** A public liveness probe only; the existing API security chain is untouched. */
@Configuration
@Profile("cloud")
public class CloudHealthConfig {
    @Bean @Order(0)
    SecurityFilterChain cloudHealthChain(HttpSecurity http) throws Exception {
        return http.securityMatcher("/healthz")
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll()).build();
    }

    @Bean
    CloudOriginValidator cloudOriginValidator(@Value("${app.cors.allowed-origins}") String origins) {
        for (String origin : origins.split(",", -1)) {
            try {
                URI uri = URI.create(origin.trim());
                if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                        || uri.getHost().contains("*") || uri.getUserInfo() != null
                        || uri.getRawPath() != null && !uri.getRawPath().isEmpty()
                        || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                    throw new IllegalArgumentException();
                }
            } catch (IllegalArgumentException ex) {
                throw new IllegalStateException("Cloud CORS requires exact HTTPS origins", ex);
            }
        }
        return new CloudOriginValidator();
    }
    static class CloudOriginValidator { }

    @Bean
    CloudDatabaseValidator cloudDatabaseValidator(@Value("${app.datasource.master.url}") String url) {
        if (!url.startsWith("jdbc:postgresql://") || !url.matches(".*[?&]sslmode=(require|verify-ca|verify-full)(?:&.*)?$")) {
            throw new IllegalStateException("Cloud PostgreSQL JDBC URL must require TLS using sslmode");
        }
        return new CloudDatabaseValidator();
    }
    static class CloudDatabaseValidator { }

    @RestController
    @Profile("cloud")
    static class HealthController {
        @GetMapping("/healthz") Map<String,String> health() {
            return Map.of("status", "UP", "environment", "main-testing");
        }
    }
}
