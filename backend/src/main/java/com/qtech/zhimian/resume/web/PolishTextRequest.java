package com.qtech.zhimian.resume.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record PolishTextRequest(
        @NotNull FieldType fieldType,
        @NotBlank @Size(max = 2000) String text,
        @Valid PolishContext context) {

    public enum FieldType {
        PROJECT_DESCRIPTION, PROJECT_BACKGROUND, PROJECT_RESULT, WORK_DESCRIPTION, HIGHLIGHT
    }

    public record PolishContext(
            @Size(max = 50) String targetRole,
            @Size(max = 30) List<@Size(max = 50) String> skills) {
    }
}
