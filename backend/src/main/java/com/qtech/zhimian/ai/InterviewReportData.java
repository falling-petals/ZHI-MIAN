package com.qtech.zhimian.ai;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.util.List;

public record InterviewReportData(
        @Min(0) @Max(100) int overallScore,
        @Size(max = 30) List<@Size(max = 200) String> strengths,
        @Size(max = 30) List<@Size(max = 200) String> improvements,
        @Size(max = 30) List<@Size(max = 1000) String> recommendations) {
}
