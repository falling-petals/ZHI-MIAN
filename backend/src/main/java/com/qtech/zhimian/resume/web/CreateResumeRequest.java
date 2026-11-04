package com.qtech.zhimian.resume.web;

import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateResumeRequest(
        @NotBlank @Size(max = 200) String title,
        @NotBlank @Size(min = 20, max = 20_000) String rawText,
        @Size(max = 200) String targetRole,
        @Size(max = 100) String targetCity,
        @Valid ResumeStructuredData structuredData) {

    public CreateResumeRequest(String title, String rawText, String targetRole, String targetCity) {
        this(title, rawText, targetRole, targetCity, null);
    }
}
