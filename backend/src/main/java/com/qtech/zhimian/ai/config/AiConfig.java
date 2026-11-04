package com.qtech.zhimian.ai.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AiConfig {

    @Bean
    @Conditional(HasAiApiKeyCondition.class)
    ChatClient zhimianChatClient(ChatModel chatModel) {
        return ChatClient.create(chatModel);
    }
}
