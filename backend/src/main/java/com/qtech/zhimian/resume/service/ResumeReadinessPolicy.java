package com.qtech.zhimian.resume.service;

import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class ResumeReadinessPolicy {

    public Result evaluate(ResumeStructuredData data) {
        List<MissingField> missing = new ArrayList<>();
        if (data == null || data.contact() == null || !hasText(data.contact().name())) {
            missing.add(MissingField.NAME);
        }
        if (data == null || !hasText(data.targetRole())) {
            missing.add(MissingField.TARGET_ROLE);
        }
        if (data == null || data.skills() == null
                || data.skills().stream().map(this::clean).filter(Objects::nonNull).distinct().findAny().isEmpty()) {
            missing.add(MissingField.SKILL);
        }
        if (data == null || data.education() == null
                || data.education().stream().noneMatch(item -> item != null && hasText(item.school()))) {
            missing.add(MissingField.EDUCATION);
        }
        return new Result(List.copyOf(missing));
    }

    public void requireReady(ResumeStructuredData data) {
        Result result = evaluate(data);
        if (!result.ready()) {
            throw new BusinessException("RESUME_INCOMPLETE", "保存前还需补充：" + result.labelsText(),
                    Map.of("missingFields", result.missingFields()));
        }
    }

    private boolean hasText(String value) {
        return clean(value) != null;
    }

    private String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public enum MissingField {
        NAME("姓名"),
        TARGET_ROLE("目标岗位"),
        SKILL("至少一项技能"),
        EDUCATION("至少一段教育经历");

        private final String label;

        MissingField(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record Result(List<MissingField> missingFields) {
        public boolean ready() {
            return missingFields.isEmpty();
        }

        public List<String> labels() {
            return missingFields.stream().map(MissingField::label).toList();
        }

        public String labelsText() {
            return String.join("、", labels());
        }
    }
}
