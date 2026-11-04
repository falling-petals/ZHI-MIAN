package com.qtech.zhimian.resume.service;

import com.qtech.zhimian.ai.PromptTemplates;
import com.qtech.zhimian.ai.StructuredAiClient;
import com.qtech.zhimian.resume.web.PolishTextRequest;
import com.qtech.zhimian.resume.web.PolishTextResult;
import org.springframework.stereotype.Service;

@Service
public class ResumePolishService {

    private final StructuredAiClient aiClient;

    public ResumePolishService(StructuredAiClient aiClient) {
        this.aiClient = aiClient;
    }

    public PolishTextResult polish(PolishTextRequest request) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("字段类型：").append(request.fieldType()).append('\n');
        if (request.context() != null) {
            if (request.context().targetRole() != null && !request.context().targetRole().isBlank()) {
                prompt.append("目标岗位：").append(request.context().targetRole()).append('\n');
            }
            if (request.context().skills() != null && !request.context().skills().isEmpty()) {
                prompt.append("候选人技能：").append(String.join("、", request.context().skills())).append('\n');
            }
        }
        prompt.append("待润色原文：\n").append(request.text());
        return aiClient.call(PromptTemplates.RESUME_POLISH, prompt.toString(), PolishTextResult.class);
    }
}
