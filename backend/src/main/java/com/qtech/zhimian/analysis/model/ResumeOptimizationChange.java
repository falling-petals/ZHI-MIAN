package com.qtech.zhimian.analysis.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record ResumeOptimizationChange(
        @NotBlank String id,
        @NotNull Kind kind,
        @NotNull Section section,
        @NotNull Field field,
        @NotBlank String label,
        @Valid TextRewritePayload textRewrite,
        @Valid SkillsPayload skills,
        @Valid ReorderPayload reorder) {

    public static ResumeOptimizationChange text(String id, Section section, Field field, String label,
            int entryIndex, Integer highlightIndex, String before, String after) {
        return new ResumeOptimizationChange(id, Kind.TEXT_REWRITE, section, field, label,
                new TextRewritePayload(entryIndex, highlightIndex, before, after), null, null);
    }

    public static ResumeOptimizationChange skills(String id, List<String> before, List<String> after) {
        return new ResumeOptimizationChange(id, Kind.SKILL_ORGANIZATION, Section.SKILLS, Field.SKILLS,
                "技能整理", null, new SkillsPayload(before, after), null);
    }

    public static ResumeOptimizationChange reorder(String id, Section section, Field field, String label,
            List<Integer> afterOrder, List<String> beforeLabels, List<String> afterLabels,
            List<String> identityKeys) {
        return new ResumeOptimizationChange(id, Kind.ENTRY_REORDER, section, field, label, null, null,
                new ReorderPayload(afterOrder, beforeLabels, afterLabels, identityKeys));
    }

    public enum Kind { TEXT_REWRITE, SKILL_ORGANIZATION, ENTRY_REORDER }
    public enum Section { SKILLS, EDUCATION, WORK_EXPERIENCE, PROJECTS }
    public enum Field {
        PROJECT_BACKGROUND,
        PROJECT_DESCRIPTION,
        PROJECT_RESULT,
        PROJECT_HIGHLIGHT,
        WORK_DESCRIPTION,
        WORK_HIGHLIGHT,
        SKILLS,
        EDUCATION_ORDER,
        WORK_ORDER,
        PROJECT_ORDER
    }

    public record TextRewritePayload(
            int entryIndex,
            Integer highlightIndex,
            @NotBlank @Size(max = 2000) String before,
            @NotBlank @Size(max = 2000) String after) { }

    public record SkillsPayload(
            @NotNull @Size(max = 30) List<@NotBlank @Size(max = 50) String> before,
            @NotNull @Size(max = 30) List<@NotBlank @Size(max = 50) String> after) { }

    public record ReorderPayload(
            @NotNull @Size(max = 30) List<Integer> afterOrder,
            @NotNull @Size(max = 30) List<String> beforeLabels,
            @NotNull @Size(max = 30) List<String> afterLabels,
            @NotNull @Size(max = 30) List<String> identityKeys) { }
}
