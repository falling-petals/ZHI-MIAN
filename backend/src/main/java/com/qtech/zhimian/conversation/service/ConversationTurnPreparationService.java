package com.qtech.zhimian.conversation.service;

import com.qtech.zhimian.conversation.agent.ConversationTurnDecision;
import com.qtech.zhimian.conversation.agent.ConversationTurnIntent;
import com.qtech.zhimian.conversation.agent.ConversationMaterialIntent;
import com.qtech.zhimian.conversation.entity.ConversationMessage;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import com.qtech.zhimian.job.entity.JobResearchTask;
import com.qtech.zhimian.job.mapper.JobResearchTaskMapper;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.conversation.web.SaveTemporaryProfileRequest;
import com.qtech.zhimian.resume.service.ResumeService;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConversationTurnPreparationService {
    private final ConversationSessionMapper sessionMapper;
    private final ConversationMessageMapper messageMapper;
    private final JobResearchTaskMapper jobTaskMapper;
    private final TemporaryProfileService temporaryProfileService;
    private final ConversationAnalysisHistoryService analysisHistory;

    public ConversationTurnPreparationService(ConversationSessionMapper sessionMapper,
            ConversationMessageMapper messageMapper, JobResearchTaskMapper jobTaskMapper,
            TemporaryProfileService temporaryProfileService) {
        this(sessionMapper, messageMapper, jobTaskMapper, temporaryProfileService, null);
    }

    @Autowired
    public ConversationTurnPreparationService(ConversationSessionMapper sessionMapper,
            ConversationMessageMapper messageMapper, JobResearchTaskMapper jobTaskMapper,
            TemporaryProfileService temporaryProfileService, ConversationAnalysisHistoryService analysisHistory) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.jobTaskMapper = jobTaskMapper;
        this.temporaryProfileService = temporaryProfileService;
        this.analysisHistory = analysisHistory;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PreparedTurn prepare(Long conversationId, String runId, ConversationTurnDecision decision) {
        sessionMapper.lockById(conversationId);
        ConversationSession session = sessionMapper.selectById(conversationId);
        ConversationMessage message = messageMapper.selectByConversationIdAndRunId(conversationId, runId);
        if (session == null || message == null) {
            throw new IllegalStateException("Conversation turn is unavailable");
        }

        temporaryProfileService.applyAgentFacts(session, decision.targetRole(), decision.city(),
                decision.profilePatch());
        TemporaryProfileService.ProfileReadiness readiness = temporaryProfileService.profileReadiness(session);
        Long savedResumeId = null;
        boolean saveRequested = isSaveRequest(message.getContent());
        if (session.getResumeId() == null && readiness.canSave() && saveRequested) {
            ResumeService.ResumeResult saved = temporaryProfileService.save(session.getUserId(), session,
                    new SaveTemporaryProfileRequest(session.getTargetRole() == null
                            ? "我的简历" : session.getTargetRole() + " 简历"));
            savedResumeId = saved.id();
            session.setResumeId(savedResumeId);
        }

        Long taskId = message.getJobResearchTaskId();
        if (taskId == null && decision.intent() == ConversationTurnIntent.START_RESEARCH
                && hasText(session.getTargetRole()) && hasText(session.getCity())) {
            JobResearchTask task = newTask(session);
            jobTaskMapper.insert(task);
            taskId = task.getId();
            message.setJobResearchTaskId(taskId);
            messageMapper.updateById(message);
            session.setJobResearchTaskId(taskId);
        }
        sessionMapper.updateById(session);

        String researchPrompt = taskId == null ? null
                : "请调研目标岗位：" + session.getTargetRole() + "；目标城市：" + session.getCity()
                        + "；用户当前需求：" + message.getContent();
        String replyOverride = null;
        if (saveRequested && savedResumeId == null) {
            replyOverride = session.getResumeId() != null
                    ? "资料已经整理好。请在下方选择“覆盖当前简历”或“另存为新版本”，数据库保存成功后我会再确认。"
                    : "这份简历还不能保存，请先补充"
                            + String.join("、", readiness.saveMissingFields()) + "。";
        }
        ConversationMaterialIntent requestedAnalysis = normalizedAnalysisIntent(decision.materialIntent());
        Long analysisResearchId = requestedAnalysis == ConversationMaterialIntent.JOB_MATCH_DIAGNOSIS
                ? session.getJobResearchTaskId() : null;
        boolean completed = analysisHistory != null && isAnalysis(requestedAnalysis)
                && analysisHistory.hasCompleted(conversationId, requestedAnalysis, session.getResumeId(),
                        analysisResearchId);
        ConversationMaterialIntent analysisIntent = isAnalysis(requestedAnalysis)
                && session.getResumeId() != null
                && (requestedAnalysis != ConversationMaterialIntent.JOB_MATCH_DIAGNOSIS
                        || analysisResearchId != null)
                && (!completed || isExplicitRefresh(message.getContent()))
                        ? requestedAnalysis : ConversationMaterialIntent.NONE;
        return new PreparedTurn(taskId, researchPrompt,
                profileReadiness(runId, decision, session, savedResumeId, saveRequested), replyOverride,
                analysisIntent);
    }

    private AgentEvent profileReadiness(String runId, ConversationTurnDecision decision,
            ConversationSession session, Long savedResumeId, boolean saveRequested) {
        TemporaryProfileService.ProfileReadiness readiness = temporaryProfileService.profileReadiness(session);
        boolean hasUsableTemporaryProfile = readiness.canSave() || readiness.canStartInterview();
        boolean hasUnsavedFacts = temporaryProfileService.hasUnsavedCandidateFacts(session);
        boolean resumeSelectionRequired = session.getResumeId() == null
                && (isAnalysis(normalizedAnalysisIntent(decision.materialIntent()))
                        || decision.materialIntent() != ConversationMaterialIntent.NONE
                                && !hasUsableTemporaryProfile && !decision.collectingProfile());
        boolean analysisTurn = isAnalysis(normalizedAnalysisIntent(decision.materialIntent()));
        boolean agentOffersSave = !analysisTurn && decision.offerSaveResume();
        boolean offerSaveResume = !resumeSelectionRequired
                && !analysisTurn && (agentOffersSave || saveRequested)
                && (hasUnsavedFacts && (session.getResumeId() != null || readiness.canSave())
                        || saveRequested && session.getResumeId() != null);
        boolean profileFlow = resumeSelectionRequired || decision.collectingProfile()
                || !decision.missingProfileFields().isEmpty() || agentOffersSave
                || offerSaveResume || saveRequested || decision.offerStartInterview() || savedResumeId != null;
        if (!profileFlow) {
            return null;
        }
        boolean collectingResume = session.getResumeId() == null
                && (decision.offerSaveResume() || saveRequested);
        List<String> nextResumeMissing = readiness.saveMissingFields().isEmpty() ? List.of()
                : List.of(readiness.saveMissingFields().getFirst());
        List<String> missingFields = resumeSelectionRequired ? List.of()
                : collectingResume && !readiness.canSave() ? nextResumeMissing
                : decision.collectingProfile() || !decision.missingProfileFields().isEmpty()
                        ? decision.missingProfileFields()
                        : session.getResumeId() == null
                                && (decision.materialIntent() == ConversationMaterialIntent.INTERVIEW
                                        || decision.offerSaveResume() || saveRequested)
                                                ? readiness.saveMissingFields() : List.of();
        boolean offerStartInterview = !resumeSelectionRequired && !decision.collectingProfile()
                && missingFields.isEmpty()
                && (session.getResumeId() != null || readiness.canStartInterview())
                && decision.offerStartInterview();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("collectingProfile", !resumeSelectionRequired && !missingFields.isEmpty());
        payload.put("missingProfileFields", missingFields);
        payload.put("offerSaveResume", offerSaveResume);
        payload.put("offerStartInterview", offerStartInterview);
        payload.put("resumeSelectionRequired", resumeSelectionRequired);
        if (decision.materialIntent() != ConversationMaterialIntent.NONE) {
            payload.put("materialIntent", normalizedAnalysisIntent(decision.materialIntent()).name());
        }
        if (session.getResumeId() != null) {
            payload.put("existingResumeId", session.getResumeId());
        }
        if (savedResumeId != null) {
            payload.put("savedResumeId", savedResumeId);
        }
        String summary = savedResumeId != null ? "已保存到我的简历。"
                : resumeSelectionRequired ? "请选择用于本次任务的简历。"
                : !missingFields.isEmpty() ? "还需补充：" + String.join("、", missingFields)
                : offerStartInterview ? "面试资料已就绪。"
                : "资料已整理完成，可以保存到我的简历。";
        return AgentEvent.resultCard(runId, 0, "profile-readiness", "求职资料", summary, payload, Instant.now());
    }

    private boolean isSaveRequest(String content) {
        if (content == null) return false;
        String normalized = content.replaceAll("\\s+", "").toLowerCase();
        if (normalized.contains("不保存") || normalized.contains("不要保存")) {
            return false;
        }
        return normalized.contains("保存")
                || normalized.contains("创建简历") || normalized.contains("生成简历")
                || normalized.contains("做一份简历")
                || List.of("是", "是的", "好", "好的", "确定", "可以").contains(normalized);
    }

    private boolean isAnalysis(ConversationMaterialIntent intent) {
        return intent == ConversationMaterialIntent.RESUME_OPTIMIZATION
                || intent == ConversationMaterialIntent.JOB_MATCH_DIAGNOSIS;
    }

    private ConversationMaterialIntent normalizedAnalysisIntent(ConversationMaterialIntent intent) {
        return intent == ConversationMaterialIntent.RESUME_DIAGNOSIS
                ? ConversationMaterialIntent.RESUME_OPTIMIZATION : intent;
    }

    private boolean isExplicitRefresh(String content) {
        return content != null && List.of("重新诊断", "重新分析", "再诊断一次", "再分析一次").stream()
                .anyMatch(content::contains);
    }

    private JobResearchTask newTask(ConversationSession session) {
        JobResearchTask task = new JobResearchTask();
        task.setUserId(session.getUserId());
        task.setRole(session.getTargetRole());
        task.setCity(session.getCity());
        task.setKeywords("");
        task.setStatus("PENDING");
        task.setSampleCount(0);
        return task;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record PreparedTurn(Long jobResearchTaskId, String researchPrompt, AgentEvent profileReadiness,
            String replyOverride, ConversationMaterialIntent analysisIntent) {
        public PreparedTurn(Long jobResearchTaskId, String researchPrompt) {
            this(jobResearchTaskId, researchPrompt, null, null, ConversationMaterialIntent.NONE);
        }

        public boolean startsResearch() {
            return jobResearchTaskId != null;
        }

        public boolean startsResumeAnalysis() {
            return analysisIntent != ConversationMaterialIntent.NONE;
        }
    }
}
