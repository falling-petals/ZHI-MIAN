package com.qtech.zhimian.analysis.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.ai.PromptTemplates;
import com.qtech.zhimian.ai.ResumeAnalysisCandidate;
import com.qtech.zhimian.ai.ResumeAnalysisData;
import com.qtech.zhimian.ai.StructuredAiClient;
import com.qtech.zhimian.analysis.entity.ResumeAnalysis;
import com.qtech.zhimian.analysis.mapper.ResumeAnalysisMapper;
import com.qtech.zhimian.analysis.model.ResumeOptimizationChange;
import com.qtech.zhimian.analysis.web.SaveResumeOptimizationRequest;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.job.entity.JobMarketSummary;
import com.qtech.zhimian.job.entity.JobResearchTask;
import com.qtech.zhimian.job.mapper.JobMarketSummaryMapper;
import com.qtech.zhimian.job.mapper.JobResearchTaskMapper;
import com.qtech.zhimian.resume.entity.Resume;
import com.qtech.zhimian.resume.mapper.ResumeMapper;
import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import com.qtech.zhimian.resume.service.ResumeService;
import com.qtech.zhimian.resume.service.ResumeReadinessPolicy;
import com.qtech.zhimian.resume.service.ResumeTextRenderer;
import com.qtech.zhimian.resume.web.CreateResumeRequest;
import com.qtech.zhimian.resume.web.UpdateResumeRequest;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class ResumeAnalysisService {
    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();
    private final ResumeAnalysisMapper analysisMapper;
    private final ResumeMapper resumeMapper;
    private final JobResearchTaskMapper taskMapper;
    private final JobMarketSummaryMapper summaryMapper;
    private final StructuredAiClient aiClient;
    private final ObjectMapper objectMapper;
    private final ResumeService resumeService;
    private final ResumeOptimizationChangeService changeService = new ResumeOptimizationChangeService();
    private final ResumeReadinessPolicy readinessPolicy = new ResumeReadinessPolicy();

    @Autowired
    public ResumeAnalysisService(ResumeAnalysisMapper analysisMapper, ResumeMapper resumeMapper,
            JobResearchTaskMapper taskMapper, JobMarketSummaryMapper summaryMapper,
            StructuredAiClient aiClient, ObjectMapper objectMapper, ResumeService resumeService) {
        this.analysisMapper = analysisMapper;
        this.resumeMapper = resumeMapper;
        this.taskMapper = taskMapper;
        this.summaryMapper = summaryMapper;
        this.aiClient = aiClient;
        this.objectMapper = objectMapper;
        this.resumeService = resumeService;
    }

    public AnalysisResult analyze(Long userId, Long resumeId) {
        return persist(userId, prepareOptimization(userId, resumeId));
    }

    public PreparedAnalysis prepare(Long userId, Long resumeId) {
        return prepareOptimization(userId, resumeId);
    }

    public PreparedAnalysis prepareOptimization(Long userId, Long resumeId) {
        Resume resume = ownedResume(userId, resumeId);
        ResumeStructuredData original = readStructuredData(resume);
        ResumeAnalysisCandidate candidate = aiClient.call(PromptTemplates.RESUME_ANALYSIS,
                analysisInput(resume, null, null), ResumeAnalysisCandidate.class);
        List<ResumeOptimizationChange> changes = changeService.build(original, candidate.optimizedResume(),
                resume.getRawText());
        ResumeAnalysisData data = new ResumeAnalysisData(candidate.matchScore(), candidate.existingSkills(),
                candidate.missingSkills(), candidate.recommendations(), changes);
        return new PreparedAnalysis(resumeId, null, data);
    }

    public PreparedAnalysis prepareJobMatch(Long userId, Long resumeId, Long taskId) {
        Resume resume = ownedResume(userId, resumeId);
        JobResearchTask task = ownedCompletedTask(userId, taskId);
        JobMarketSummary summary = requiredSummary(taskId);
        ResumeAnalysisCandidate candidate = aiClient.call(PromptTemplates.JOB_MATCH_ANALYSIS,
                analysisInput(resume, task, summary), ResumeAnalysisCandidate.class);
        ResumeAnalysisData diagnosisOnly = new ResumeAnalysisData(candidate.matchScore(), candidate.existingSkills(),
                candidate.missingSkills(), candidate.recommendations(), List.of());
        return new PreparedAnalysis(resumeId, taskId, diagnosisOnly);
    }

    public AnalysisResult persist(Long userId, PreparedAnalysis prepared) {
        ownedResume(userId, prepared.resumeId());
        ResumeAnalysis analysis = new ResumeAnalysis();
        analysis.setUserId(userId);
        analysis.setResumeId(prepared.resumeId());
        analysis.setJobResearchTaskId(prepared.jobResearchTaskId());
        analysis.setAnalysisData(toJson(prepared.data()));
        analysisMapper.insert(analysis);
        return new AnalysisResult(analysis.getId(), analysis.getResumeId(), analysis.getJobResearchTaskId(),
                prepared.data());
    }

    public AnalysisResult analyze(Long userId, Long resumeId, Long researchTaskId) {
        return persist(userId, prepareJobMatch(userId, resumeId, researchTaskId));
    }

    public ResumeService.ResumeResult saveOptimized(Long userId, Long analysisId,
            SaveResumeOptimizationRequest request) {
        ResumeAnalysis analysis = analysisMapper.selectById(analysisId);
        if (analysis == null || !userId.equals(analysis.getUserId())) {
            throw new BusinessException("RESUME_ANALYSIS_NOT_FOUND", "简历优化结果不存在");
        }
        ResumeAnalysisData data = readAnalysisData(analysis.getAnalysisData());
        List<String> selectedIds = request == null || request.selectedChangeIds() == null
                ? List.of() : request.selectedChangeIds();
        if (selectedIds.isEmpty() || new HashSet<>(selectedIds).size() != selectedIds.size()) {
            throw invalidChanges();
        }
        Map<String, ResumeOptimizationChange> available = new LinkedHashMap<>();
        for (ResumeOptimizationChange change : data.optimizationChanges()) {
            if (change == null || available.put(change.id(), change) != null) {
                throw new BusinessException("RESUME_OPTIMIZATION_INVALID", "优化结果已失效，请重新运行优化");
            }
        }
        List<ResumeOptimizationChange> selected = new ArrayList<>();
        for (String id : selectedIds) {
            ResumeOptimizationChange change = available.get(id);
            if (change == null) throw invalidChanges();
            selected.add(change);
        }
        ResumeService.ResumeResult base = resumeService.getById(userId, analysis.getResumeId());
        ResumeStructuredData applied = changeService.apply(base.structuredData(), selected);
        if (!VALIDATOR.validate(applied).isEmpty()) {
            throw new BusinessException("RESUME_OPTIMIZATION_INVALID", "优化结果不符合简历结构要求，请重新运行优化");
        }
        readinessPolicy.requireReady(applied);
        String rawText = ResumeTextRenderer.render(applied);
        String targetRole = hasText(applied.targetRole()) ? applied.targetRole() : base.targetRole();
        String targetCity = applied.contact() != null && hasText(applied.contact().city())
                ? applied.contact().city() : base.targetCity();
        if (request.mode() == SaveResumeOptimizationRequest.SaveMode.OVERWRITE) {
            return resumeService.updateStructured(userId, base.id(),
                    new UpdateResumeRequest(base.title(), rawText, targetRole, targetCity), applied);
        }
        return resumeService.saveStructuredVersion(userId,
                new CreateResumeRequest(base.title(), rawText, targetRole, targetCity), applied);
    }

    private Resume ownedResume(Long userId, Long resumeId) {
        Resume resume = resumeMapper.selectByIdAndUserId(resumeId, userId);
        if (resume == null) {
            throw new BusinessException("RESUME_NOT_FOUND", "简历不存在");
        }
        return resume;
    }

    private JobResearchTask ownedCompletedTask(Long userId, Long taskId) {
        JobResearchTask task = taskId == null ? null : taskMapper.selectById(taskId);
        if (task == null || !userId.equals(task.getUserId())) {
            throw new BusinessException("JOB_RESEARCH_NOT_FOUND", "岗位调研不存在");
        }
        if (!"SUCCEEDED".equals(task.getStatus())) {
            throw new BusinessException("JOB_RESEARCH_NOT_READY", "岗位调研尚未完成");
        }
        return task;
    }

    private JobMarketSummary requiredSummary(Long taskId) {
        JobMarketSummary summary = summaryMapper.selectOne(new LambdaQueryWrapper<JobMarketSummary>()
                .eq(JobMarketSummary::getTaskId, taskId));
        if (summary == null || summary.getSummaryData() == null || summary.getSummaryData().isBlank()) {
            throw new BusinessException("JOB_RESEARCH_RESULT_NOT_FOUND", "岗位调研结果不存在");
        }
        return summary;
    }

    private String analysisInput(Resume resume, JobResearchTask task, JobMarketSummary summary) {
        Map<String, Object> resumeData = new LinkedHashMap<>();
        resumeData.put("rawText", resume.getRawText());
        resumeData.put("structuredData", resume.getStructuredData());
        resumeData.put("targetRole", resume.getTargetRole());
        resumeData.put("targetCity", resume.getTargetCity());
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("resume", resumeData);
        if (task != null && summary != null) {
            Map<String, Object> researchData = new LinkedHashMap<>();
            researchData.put("role", task.getRole());
            researchData.put("city", task.getCity());
            researchData.put("marketSummary", summary.getSummaryData());
            input.put("jobResearch", researchData);
        }
        return toJson(input);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("结构化数据序列化失败", exception);
        }
    }

    private ResumeAnalysisData readAnalysisData(String value) {
        try {
            return objectMapper.readValue(value, ResumeAnalysisData.class);
        } catch (JsonProcessingException exception) {
            throw new BusinessException("RESUME_OPTIMIZATION_INVALID", "优化后的简历暂时无法保存，请重新优化");
        }
    }

    private ResumeStructuredData readStructuredData(Resume resume) {
        if (resume.getStructuredData() == null || resume.getStructuredData().isBlank()) {
            throw new BusinessException("RESUME_OPTIMIZATION_INVALID", "请先在我的简历中补全结构化信息后再优化");
        }
        try {
            return objectMapper.readValue(resume.getStructuredData(), ResumeStructuredData.class);
        } catch (JsonProcessingException exception) {
            throw new BusinessException("RESUME_OPTIMIZATION_INVALID", "简历结构化信息无法读取，请先重新保存简历");
        }
    }

    private BusinessException invalidChanges() {
        return new BusinessException("RESUME_OPTIMIZATION_CHANGE_INVALID", "请选择当前优化结果中的有效修改");
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record AnalysisResult(Long id, Long resumeId, Long jobResearchTaskId, ResumeAnalysisData data) { }
    public record PreparedAnalysis(Long resumeId, Long jobResearchTaskId, ResumeAnalysisData data) { }
}
