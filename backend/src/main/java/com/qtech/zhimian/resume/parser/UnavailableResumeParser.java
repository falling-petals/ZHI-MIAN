package com.qtech.zhimian.resume.parser;

import com.qtech.zhimian.common.exception.BusinessException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!demo")
@ConditionalOnMissingBean(ChatClient.class)
public class UnavailableResumeParser implements ResumeParser {

    @Override
    public ResumeStructuredData parse(String rawText) {
        throw new BusinessException("AI_OUTPUT_INVALID", "简历结构化解析失败");
    }
}
