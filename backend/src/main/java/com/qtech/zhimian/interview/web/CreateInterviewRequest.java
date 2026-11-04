package com.qtech.zhimian.interview.web;

import jakarta.validation.constraints.NotNull;

public record CreateInterviewRequest(@NotNull Long conversationId, Long resumeId, Long jobResearchTaskId) { }
