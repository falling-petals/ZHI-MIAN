package com.qtech.zhimian.ai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record InterviewQuestionSet(
        @Size(min = 1, max = 1) List<@Valid Question> questions) {

    public record Question(
            @NotBlank @Size(max = 1000) String question,
            @Size(max = 50) String category,
            @Min(1) @Max(5) int difficulty) {
    }
}
