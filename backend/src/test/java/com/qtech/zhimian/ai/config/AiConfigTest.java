package com.qtech.zhimian.ai.config;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AiConfigTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(AiConfig.class)
            .withBean(ChatModel.class, () -> mock(ChatModel.class));

    @Test
    void doesNotCreateChatClientWhenApiKeyIsBlank() {
        contextRunner.withPropertyValues("spring.ai.dashscope.api-key=")
                .run(context -> assertThat(context).doesNotHaveBean(ChatClient.class));
    }

    @Test
    void createsChatClientWhenChatModelComesFromAutoConfiguration() {
        new ApplicationContextRunner()
                .withUserConfiguration(AiConfig.class)
                .withConfiguration(AutoConfigurations.of(AutoConfiguredChatModel.class))
                .withPropertyValues("spring.ai.dashscope.api-key=test-key")
                .run(context -> assertThat(context).hasSingleBean(ChatClient.class));
    }

    @AutoConfiguration
    static class AutoConfiguredChatModel {

        @Bean
        ChatModel chatModel() {
            return mock(ChatModel.class);
        }
    }
}
