package com.qtech.zhimian.resume.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import java.util.List;
import org.junit.jupiter.api.Test;

class ResumeReadinessPolicyTest {
    private final ResumeReadinessPolicy policy = new ResumeReadinessPolicy();

    @Test
    void requiresNameRoleOneSkillAndEducationSchool() {
        ResumeReadinessPolicy.Result result = policy.evaluate(new ResumeStructuredData(
                new ResumeStructuredData.Contact(" ", null, null, null),
                "", null, null, List.of("  "),
                List.of(new ResumeStructuredData.Education(" ", null, null, null)),
                List.of(), List.of(), List.of()));

        assertThat(result.missingFields()).containsExactly(
                ResumeReadinessPolicy.MissingField.NAME,
                ResumeReadinessPolicy.MissingField.TARGET_ROLE,
                ResumeReadinessPolicy.MissingField.SKILL,
                ResumeReadinessPolicy.MissingField.EDUCATION);
    }

    @Test
    void acceptsTheSharedMinimumAndLeavesContactAndExperienceOptional() {
        ResumeStructuredData data = new ResumeStructuredData(
                new ResumeStructuredData.Contact("小明", null, null, null),
                "Java 后端工程师", null, null, List.of("Java"),
                List.of(new ResumeStructuredData.Education("青岛理工大学", null, null, null)),
                List.of(), List.of(), List.of());

        assertThat(policy.evaluate(data).ready()).isTrue();
    }

    @Test
    void exposesOrderedMissingFieldsInBusinessErrorData() {
        assertThatThrownBy(() -> policy.requireReady(null))
                .isInstanceOfSatisfying(BusinessException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo("RESUME_INCOMPLETE");
                    assertThat(exception.getData()).isEqualTo(java.util.Map.of("missingFields", List.of(
                            ResumeReadinessPolicy.MissingField.NAME,
                            ResumeReadinessPolicy.MissingField.TARGET_ROLE,
                            ResumeReadinessPolicy.MissingField.SKILL,
                            ResumeReadinessPolicy.MissingField.EDUCATION)));
                });
    }
}
