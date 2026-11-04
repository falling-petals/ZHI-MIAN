package com.qtech.zhimian.ai;

import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;

public record ResumeAnalysisCandidate(
        @Min(0) @Max(100) int matchScore,
        @Size(max = 30) List<@Size(max = 50) String> existingSkills,
        @Size(max = 30) List<@Size(max = 50) String> missingSkills,
        @Valid @Size(max = 30) List<ResumeAnalysisData.Recommendation> recommendations,
        @Valid ResumeStructuredData optimizedResume) { }
