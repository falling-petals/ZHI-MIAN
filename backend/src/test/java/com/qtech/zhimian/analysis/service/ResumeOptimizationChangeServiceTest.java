package com.qtech.zhimian.analysis.service;

import com.qtech.zhimian.analysis.model.ResumeOptimizationChange;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResumeOptimizationChangeServiceTest {
    private final ResumeOptimizationChangeService service = new ResumeOptimizationChangeService();

    @Test
    void buildsAndAppliesOnlyAllowedProjectText() {
        ResumeStructuredData original = resume("原项目描述", List.of("Java"));
        ResumeStructuredData candidate = resume("优化后的项目描述", List.of("Java"));

        List<ResumeOptimizationChange> changes = service.build(original, candidate, "原项目描述");
        ResumeStructuredData applied = service.apply(original, changes);

        assertThat(changes).singleElement().satisfies(change -> {
            assertThat(change.kind()).isEqualTo(ResumeOptimizationChange.Kind.TEXT_REWRITE);
            assertThat(change.field()).isEqualTo(ResumeOptimizationChange.Field.PROJECT_DESCRIPTION);
        });
        assertThat(applied.projects().getFirst().description()).isEqualTo("优化后的项目描述");
        assertThat(applied.contact()).isEqualTo(original.contact());
    }

    @Test
    void filtersAddedSkillsAndNewNumbers() {
        ResumeStructuredData original = resume("负责预约流程", List.of("Java"));
        ResumeStructuredData candidate = resume("负责预约流程并提升 50%", List.of("Java", "Redis"));

        assertThat(service.build(original, candidate, "负责预约流程")).isEmpty();
    }

    @Test
    void rejectsAChangeWhenTheOriginalValueIsStale() {
        ResumeStructuredData original = resume("原项目描述", List.of("Java"));
        List<ResumeOptimizationChange> changes = service.build(original,
                resume("优化后的项目描述", List.of("Java")), "原项目描述");

        assertThatThrownBy(() -> service.apply(resume("用户已经修改", List.of("Java")), changes))
                .isInstanceOfSatisfying(BusinessException.class,
                         exception -> assertThat(exception.getCode()).isEqualTo("RESUME_OPTIMIZATION_STALE"));
    }

    @Test
    void appliesSkillOrganizationWithTheSameWhitespaceNormalizationUsedDuringBuild() {
        ResumeStructuredData original = resume("原项目描述", List.of(" Java ", "Spring Boot"));
        List<ResumeOptimizationChange> changes = service.build(original,
                resume("原项目描述", List.of("Spring Boot", "Java")), "原项目描述");

        ResumeStructuredData applied = service.apply(original, changes);

        assertThat(changes).singleElement().satisfies(change ->
                assertThat(change.kind()).isEqualTo(ResumeOptimizationChange.Kind.SKILL_ORGANIZATION));
        assertThat(applied.skills()).containsExactly("Spring Boot", "Java");
    }

    private ResumeStructuredData resume(String projectDescription, List<String> skills) {
        return new ResumeStructuredData(
                new ResumeStructuredData.Contact("小明", "青岛", null, null),
                "Java 后端工程师", null, null, skills,
                List.of(new ResumeStructuredData.Education("青岛理工大学", "本科", "软件工程", "2022-2026")),
                List.of(),
                List.of(new ResumeStructuredData.Project("预约系统", "2025", "后端开发", null,
                        "Java", null, projectDescription, List.of("完成接口设计"))),
                List.of());
    }
}
