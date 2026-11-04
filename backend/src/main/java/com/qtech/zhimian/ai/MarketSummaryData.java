package com.qtech.zhimian.ai;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record MarketSummaryData(
        @NotEmpty @Size(max = 30) List<@NotBlank @Size(max = 50) String> requiredSkills,
        @NotEmpty @Size(max = 30) List<@NotBlank @Size(max = 50) String> preferredSkills,
        @NotEmpty @Size(max = 30) List<@NotBlank @Size(max = 50) String> marketKeywords,
        @NotBlank @Size(max = 1000) String summary) {
}
