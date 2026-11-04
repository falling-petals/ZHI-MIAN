package com.qtech.zhimian.analysis.web;

import jakarta.validation.constraints.NotNull;

public record CreateAnalysisRequest(@NotNull Long resumeId) { }
