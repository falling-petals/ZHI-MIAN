package com.qtech.zhimian.conversation.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SendConversationMessageRequest(
        @NotBlank @Size(max = 4000) String message,
        Long resumeId,
        @Size(max = 20_000) String jobDescription,
        @Size(max = 200) String jobDescriptionName,
        Long jobResearchTaskId,
        @Size(max = 100) String idempotencyKey) {

    public SendConversationMessageRequest(String message, String idempotencyKey) {
        this(message, null, null, null, null, idempotencyKey);
    }
}
