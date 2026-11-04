package com.qtech.zhimian.conversation.web;

import jakarta.validation.constraints.NotBlank;

import java.time.Instant;

/** Request and response records shared by conversation web endpoints. */
public final class ConversationDtos {

    private ConversationDtos() {
    }

    public record CreateConversationRequest(@NotBlank String message, Long resumeId, String idempotencyKey) {
    }

    public record SendMessageRequest(@NotBlank String message, String idempotencyKey) {
    }

    public record RunResponse(String runId) {
    }

    public record ConversationMessage(Long id, ConversationRole role, String content, Long sequence,
                                      String runId, Instant timestamp) {
    }

    public record ConversationSummary(Long id, String title, String status, String activeRunId,
                                      Instant createdAt, Instant updatedAt) {
    }
}
