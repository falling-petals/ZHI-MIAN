package com.qtech.zhimian.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.qtech.zhimian.analysis.model.ResumeOptimizationChange;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ResumeAnalysisData(
        @Min(0) @Max(100) int matchScore,
        @Size(max = 30) List<@Size(max = 50) String> existingSkills,
        @Size(max = 30) List<@Size(max = 50) String> missingSkills,
        @Size(max = 30) List<@Valid Recommendation> recommendations,
        @Size(max = 200) List<@Valid ResumeOptimizationChange> optimizationChanges) {

    public ResumeAnalysisData {
        existingSkills = existingSkills == null ? List.of() : List.copyOf(existingSkills);
        missingSkills = missingSkills == null ? List.of() : List.copyOf(missingSkills);
        recommendations = recommendations == null ? List.of() : List.copyOf(recommendations);
        optimizationChanges = optimizationChanges == null ? List.of() : List.copyOf(optimizationChanges);
    }

    public ResumeAnalysisData(int matchScore, List<String> existingSkills, List<String> missingSkills,
            List<Recommendation> recommendations) {
        this(matchScore, existingSkills, missingSkills, recommendations, List.of());
    }

    public record Recommendation(
            Priority priority,
            @NotBlank @Size(max = 1000) String issue,
            @NotBlank @Size(max = 1000) String evidence,
            @NotBlank @Size(max = 1000) String action,
            @NotBlank @Size(max = 2000) String rewriteExample) { }

    public enum Priority {
        HIGH,
        MEDIUM,
        LOW
    }
}
