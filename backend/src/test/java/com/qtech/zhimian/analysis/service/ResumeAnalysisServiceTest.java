package com.qtech.zhimian.analysis.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.analysis.entity.ResumeAnalysis;
import com.qtech.zhimian.analysis.mapper.ResumeAnalysisMapper;
import com.qtech.zhimian.analysis.model.ResumeOptimizationChange;
import com.qtech.zhimian.analysis.web.SaveResumeOptimizationRequest;
import com.qtech.zhimian.ai.ResumeAnalysisCandidate;
import com.qtech.zhimian.ai.ResumeAnalysisData;
import com.qtech.zhimian.ai.StructuredAiClient;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.job.entity.JobMarketSummary;
import com.qtech.zhimian.job.entity.JobResearchTask;
import com.qtech.zhimian.job.mapper.JobMarketSummaryMapper;
import com.qtech.zhimian.job.mapper.JobResearchTaskMapper;
import com.qtech.zhimian.resume.entity.Resume;
import com.qtech.zhimian.resume.mapper.ResumeMapper;
import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import com.qtech.zhimian.resume.service.ResumeService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ResumeAnalysisServiceTest {

    @Mock private ResumeAnalysisMapper analysisMapper;
    @Mock private ResumeMapper resumeMapper;
    @Mock private JobResearchTaskMapper taskMapper;
    @Mock private JobMarketSummaryMapper summaryMapper;
    @Mock private StructuredAiClient aiClient;
    @Mock private ResumeService resumeService;

    @Test
    void rejectsAnalysisWhenResearchIsNotSucceeded() {
        JobResearchTask task = taskWithStatus("RUNNING");
        given(taskMapper.selectById(9L)).willReturn(task);
        given(resumeMapper.selectByIdAndUserId(7L, 1L)).willReturn(resumeWithText("熟悉 Java"));
        ResumeAnalysisService service = service();

        assertThatThrownBy(() -> service.analyze(1L, 7L, 9L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("岗位调研尚未完成");
    }

    @Test
    void sendsRawResumeFactsWithTheStructuredResumeAndMarketSummary() {
        Resume resume = resumeWithText("必须发送的原始简历全文");
        resume.setStructuredData("{\"skills\":[\"Java\"]}");
        JobResearchTask task = taskWithStatus("SUCCEEDED");
        JobMarketSummary summary = new JobMarketSummary();
        summary.setSummaryData("{\"requiredSkills\":[\"Redis\"]}");
        ResumeAnalysisCandidate candidate = analysisCandidate();
        given(resumeMapper.selectByIdAndUserId(7L, 1L)).willReturn(resume);
        given(taskMapper.selectById(9L)).willReturn(task);
        given(summaryMapper.selectOne(any())).willReturn(summary);
        given(aiClient.call(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq(ResumeAnalysisCandidate.class))).willReturn(candidate);
        given(analysisMapper.insert(any(ResumeAnalysis.class))).willAnswer(invocation -> {
            invocation.getArgument(0, ResumeAnalysis.class).setId(13L);
            return 1;
        });

        ResumeAnalysisService.AnalysisResult result = service().analyze(1L, 7L, 9L);

        ArgumentCaptor<String> input = ArgumentCaptor.forClass(String.class);
        verify(aiClient).call(org.mockito.ArgumentMatchers.anyString(), input.capture(),
                org.mockito.ArgumentMatchers.eq(ResumeAnalysisCandidate.class));
        assertThat(input.getValue()).contains("rawText", "必须发送的原始简历全文", "structuredData", "marketSummary");
        assertThat(result.data().matchScore()).isEqualTo(candidate.matchScore());
        assertThat(result.data().optimizationChanges()).isEmpty();
    }

    @Test
    void analyzesResumeWhenOptionalTargetFieldsAreAbsent() {
        Resume resume = resumeWithText("简历内容");
        resume.setTargetRole(null);
        resume.setTargetCity(null);
        JobResearchTask task = taskWithStatus("SUCCEEDED");
        JobMarketSummary summary = new JobMarketSummary();
        summary.setSummaryData("{\"requiredSkills\":[\"Redis\"]}");
        given(resumeMapper.selectByIdAndUserId(7L, 1L)).willReturn(resume);
        given(taskMapper.selectById(9L)).willReturn(task);
        given(summaryMapper.selectOne(any())).willReturn(summary);
        given(aiClient.call(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq(ResumeAnalysisCandidate.class))).willReturn(analysisCandidate());
        given(analysisMapper.insert(any(ResumeAnalysis.class))).willReturn(1);

        assertThat(service().analyze(1L, 7L, 9L).data().matchScore()).isEqualTo(82);
    }

    @Test
    void savesTheStructuredOptimizationDraftAsANewVersion() throws Exception {
        ResumeStructuredData original = new ResumeStructuredData(
                new ResumeStructuredData.Contact("小明", "青岛", null, "test@example.com"),
                "Java 后端工程师", null, null, List.of("Java"),
                List.of(new ResumeStructuredData.Education("青岛理工大学", "本科", "软件工程", "2022-2026")),
                List.of(), List.of(new ResumeStructuredData.Project("预约系统", "2025", "后端开发", null,
                        "Java", null, "原项目描述", List.of("完成接口设计"))), List.of());
        ResumeStructuredData optimized = new ResumeStructuredData(original.contact(), original.targetRole(), null,
                null, original.skills(), original.education(), List.of(),
                List.of(new ResumeStructuredData.Project("预约系统", "2025", "后端开发", null,
                        "Java", null, "优化后的项目描述", List.of("完成接口设计"))), List.of());
        ResumeOptimizationChange change = ResumeOptimizationChange.text("change-1",
                ResumeOptimizationChange.Section.PROJECTS,
                ResumeOptimizationChange.Field.PROJECT_DESCRIPTION, "项目经历 1 · 描述", 0, null,
                "原项目描述", "优化后的项目描述");
        ResumeAnalysis analysis = new ResumeAnalysis();
        analysis.setId(13L);
        analysis.setUserId(1L);
        analysis.setResumeId(7L);
        analysis.setAnalysisData(new ObjectMapper().writeValueAsString(new ResumeAnalysisData(
                82, List.of("Java"), List.of(), List.of(), List.of(change))));
        ResumeService.ResumeResult base = new ResumeService.ResumeResult(7L, "Java 简历", 2,
                "原始简历正文内容足够长", "Java 后端工程师", "青岛", original);
        ResumeService.ResumeResult saved = new ResumeService.ResumeResult(8L, "Java 简历", 3,
                "优化后的简历正文内容足够长", "Java 后端工程师", "青岛", optimized);
        given(analysisMapper.selectById(13L)).willReturn(analysis);
        given(resumeService.getById(1L, 7L)).willReturn(base);
        given(resumeService.saveStructuredVersion(org.mockito.ArgumentMatchers.eq(1L), any(),
                org.mockito.ArgumentMatchers.eq(optimized))).willReturn(saved);

        ResumeService.ResumeResult result = service().saveOptimized(1L, 13L,
                new SaveResumeOptimizationRequest(SaveResumeOptimizationRequest.SaveMode.NEW_VERSION,
                        List.of("change-1")));

        assertThat(result.id()).isEqualTo(8L);
        verify(resumeService).saveStructuredVersion(org.mockito.ArgumentMatchers.eq(1L), any(),
                org.mockito.ArgumentMatchers.eq(optimized));
    }

    private ResumeAnalysisService service() {
        return new ResumeAnalysisService(analysisMapper, resumeMapper, taskMapper, summaryMapper, aiClient,
                new ObjectMapper(), resumeService);
    }

    private JobResearchTask taskWithStatus(String status) {
        JobResearchTask task = new JobResearchTask();
        task.setId(9L);
        task.setUserId(1L);
        task.setStatus(status);
        return task;
    }

    private Resume resumeWithText(String rawText) {
        Resume resume = new Resume();
        resume.setId(7L);
        resume.setUserId(1L);
        resume.setTitle("Java 后端工程师");
        resume.setVersionNo(3);
        resume.setRawText(rawText);
        resume.setTargetRole("Java 后端工程师");
        resume.setTargetCity("青岛");
        return resume;
    }

    private ResumeAnalysisCandidate analysisCandidate() {
        return new ResumeAnalysisCandidate(82, List.of("Java"), List.of("Redis"),
                List.of(new ResumeAnalysisData.Recommendation(ResumeAnalysisData.Priority.HIGH, "缺少缓存经验", "岗位普遍要求 Redis",
                        "完成缓存项目后再补充真实经历", "完成热点数据缓存实践后，按真实结果描述。")), null);
    }
}
