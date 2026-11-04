package com.qtech.zhimian.resume.parser;

import com.qtech.zhimian.ai.PromptTemplates;
import com.qtech.zhimian.ai.StructuredAiClient;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!demo")
@ConditionalOnBean(ChatClient.class)
public class ChatClientResumeParser implements ResumeParser {

    private final StructuredAiClient aiClient;

    public ChatClientResumeParser(StructuredAiClient aiClient) {
        this.aiClient = aiClient;
    }

    @Override
    public ResumeStructuredData parse(String rawText) {
        return aiClient.call(PromptTemplates.RESUME_PARSE, rawText, ResumeStructuredData.class);
    }
}
