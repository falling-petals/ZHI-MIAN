package com.qtech.zhimian;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuntimeConfigurationTest {

    private static final Path RUNTIME_CONFIG = Path.of("src/main/resources/application.yml");

    @Test
    void runtimeConfigurationDisablesFlywayAndProvidesEnvironmentOverridableDatasource() throws IOException {
        String config = Files.readString(RUNTIME_CONFIG).replace("\r\n", "\n");

        assertTrue(config.contains("url: ${SPRING_DATASOURCE_URL:jdbc:mysql://localhost:3306/zhimian}"));
        assertTrue(config.contains("flyway:\n    enabled: false"));
        assertTrue(config.contains("api-key: ${DASHSCOPE_API_KEY:}"));
        assertTrue(config.contains("model: ${ZHIMIAN_AI_MODEL:qwen-plus}"));
        assertFalse(config.contains("zhimian:\n  ai:"));
        assertFalse(config.contains("org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"));
    }
}
