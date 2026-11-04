package com.qtech.zhimian.conversation.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record EditLatestMessageRequest(
        @NotBlank @Size(max = 4000) String message,
        @NotBlank @Size(max = 100) String idempotencyKey) { }
