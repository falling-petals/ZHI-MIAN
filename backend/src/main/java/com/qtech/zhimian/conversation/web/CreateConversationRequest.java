package com.qtech.zhimian.conversation.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateConversationRequest(
        @NotBlank @Size(max = 4000) String message,
        Long resumeId,
        @Size(max = 20_000) String jobDescription,
        @Size(max = 200) String jobDescriptionName,
        Long jobResearchTaskId,
        @Size(max = 100) String idempotencyKey) {

    public CreateConversationRequest(String message, Long resumeId, String idempotencyKey) {
        this(message, resumeId, null, null, null, idempotencyKey);
    }
}
