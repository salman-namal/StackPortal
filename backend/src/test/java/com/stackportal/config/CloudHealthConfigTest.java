package com.stackportal.config;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class CloudHealthConfigTest {
    @Test void healthIncludesTestingEnvironment() {
        assertThat(new CloudHealthConfig.HealthController().health())
                .containsEntry("status", "UP")
                .containsEntry("environment", "main-testing");
    }
    @Test void requiresExplicitHttpsOrigins() {
        var config = new CloudHealthConfig();
        assertThatCode(() -> config.cloudOriginValidator("https://example.pages.dev,https://shop.example.com"))
                .doesNotThrowAnyException();
        for (String value : new String[]{"*", "https://*.pages.dev", "http://example.com", "https://example.com/path", ""}) {
            assertThatThrownBy(() -> config.cloudOriginValidator(value)).isInstanceOf(IllegalStateException.class);
        }
    }
    @Test void requiresPostgresTls() {
        var config = new CloudHealthConfig();
        assertThatCode(() -> config.cloudDatabaseValidator("jdbc:postgresql://db.example:5432/app?sslmode=verify-full"))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> config.cloudDatabaseValidator("jdbc:postgresql://db.example:5432/app"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> config.cloudDatabaseValidator("jdbc:postgresql://db.example:5432/app?sslmode=disable"))
                .isInstanceOf(IllegalStateException.class);
    }
}
