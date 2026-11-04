package com.qtech.zhimian.analysis.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

public record SaveResumeOptimizationRequest(
        @NotNull SaveMode mode,
        @Size(max = 200) List<@NotBlank String> selectedChangeIds) {
    public enum SaveMode {
        OVERWRITE,
        NEW_VERSION
    }
}
