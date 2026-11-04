package com.qtech.zhimian.job.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateJobResearchRequest(
        @NotBlank @Size(max = 200) String role,
        @NotBlank @Size(max = 100) String city,
        @Size(max = 500) String keywords) {
}
