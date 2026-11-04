package com.qtech.zhimian.ai;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.util.List;

public record TurnEvaluation(
        @Min(0) @Max(100) int score,
        @Size(max = 30) List<@Size(max = 200) String> strengths,
        @Size(max = 30) List<@Size(max = 200) String> improvements,
        @Size(max = 1000) String feedback,
        boolean followUp,
        @Size(max = 1000) String nextQuestion,
        @Size(max = 50) String nextCategory,
        @Min(1) @Max(5) Integer nextDifficulty,
        boolean shouldFinish) {

    public TurnEvaluation(int score, List<String> strengths, List<String> improvements,
            String feedback, boolean followUp) {
        this(score, strengths, improvements, feedback, followUp, null, null, null, false);
    }
}
