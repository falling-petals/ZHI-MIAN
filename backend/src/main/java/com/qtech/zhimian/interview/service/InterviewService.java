package com.qtech.zhimian.interview.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.ai.InterviewQuestionSet;
import com.qtech.zhimian.ai.InterviewReportData;
import com.qtech.zhimian.ai.PromptTemplates;
import com.qtech.zhimian.ai.StructuredAiClient;
import com.qtech.zhimian.ai.TurnEvaluation;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import com.qtech.zhimian.conversation.service.TemporaryProfileService;
import com.qtech.zhimian.interview.entity.InterviewSession;
import com.qtech.zhimian.interview.entity.InterviewTurn;
import com.qtech.zhimian.interview.mapper.InterviewSessionMapper;
import com.qtech.zhimian.interview.mapper.InterviewTurnMapper;
import com.qtech.zhimian.interview.web.InterviewSummary;
import com.qtech.zhimian.job.entity.JobMarketSummary;
import com.qtech.zhimian.job.entity.JobResearchTask;
import com.qtech.zhimian.job.mapper.JobMarketSummaryMapper;
import com.qtech.zhimian.job.mapper.JobResearchTaskMapper;
import com.qtech.zhimian.resume.entity.Resume;
import com.qtech.zhimian.resume.mapper.ResumeMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InterviewService {
    private static final int MAX_TURNS = 10;
    private static final int MIN_ANSWERED_TURNS = 1;

    private final InterviewSessionMapper sessionMapper;
    private final InterviewTurnMapper turnMapper;
    private final ResumeMapper resumeMapper;
    private final JobResearchTaskMapper taskMapper;
    private final JobMarketSummaryMapper summaryMapper;
    private final StructuredAiClient aiClient;
    private final ObjectMapper objectMapper;
    private final ConversationSessionMapper conversationMapper;
    private final TemporaryProfileService temporaryProfileService;

    public InterviewService(InterviewSessionMapper sessionMapper, InterviewTurnMapper turnMapper,
            ResumeMapper resumeMapper, JobResearchTaskMapper taskMapper, JobMarketSummaryMapper summaryMapper,
            StructuredAiClient aiClient, ObjectMapper objectMapper) {
        this(sessionMapper, turnMapper, resumeMapper, taskMapper, summaryMapper, aiClient, objectMapper, null, null);
    }

    @Autowired
    public InterviewService(InterviewSessionMapper sessionMapper, InterviewTurnMapper turnMapper,
            ResumeMapper resumeMapper, JobResearchTaskMapper taskMapper, JobMarketSummaryMapper summaryMapper,
            StructuredAiClient aiClient, ObjectMapper objectMapper, ConversationSessionMapper conversationMapper,
            TemporaryProfileService temporaryProfileService) {
        this.sessionMapper = sessionMapper;
        this.turnMapper = turnMapper;
        this.resumeMapper = resumeMapper;
        this.taskMapper = taskMapper;
        this.summaryMapper = summaryMapper;
        this.aiClient = aiClient;
        this.objectMapper = objectMapper;
        this.conversationMapper = conversationMapper;
        this.temporaryProfileService = temporaryProfileService;
    }

    @Transactional
    public SessionResult create(Long userId, Long resumeId, Long conversationId, Long taskId) {
        ConversationSession conversation = ownedConversation(userId, conversationId);
        CandidateProfile candidate = candidateForCreate(userId, resumeId, conversation);
        Long resolvedTaskId = taskId != null ? taskId : conversation.getJobResearchTaskId();
        JobContext job = jobContextForCreate(userId, resolvedTaskId, conversation);
        InterviewQuestionSet questionSet = aiClient.call(PromptTemplates.INTERVIEW_QUESTIONS,
                context(null, candidate.structuredData(), job, List.of()), InterviewQuestionSet.class);
        InterviewSession session = new InterviewSession();
        session.setUserId(userId);
        session.setResumeId(candidate.resumeId());
        session.setConversationId(conversationId);
        session.setJobResearchTaskId(resolvedTaskId);
        session.setStatus("IN_PROGRESS");
        sessionMapper.insert(session);

        InterviewQuestionSet.Question question = questionSet.questions().get(0);
        InterviewTurn turn = new InterviewTurn();
        turn.setSessionId(session.getId());
        turn.setTurnNo(1);
        turn.setQuestionText(question.question());
        turn.setFollowUp(false);
        turnMapper.insert(turn);
        return getById(userId, session.getId());
    }

    public List<InterviewSummary> list(Long userId) {
        return sessionMapper.selectSummariesByUserId(userId);
    }

    public SessionResult getById(Long userId, Long sessionId) {
        InterviewSession session = ownedSession(userId, sessionId);
        return toResult(session, turns(sessionId));
    }

    @Transactional
    public SubmissionResult submitAnswer(Long userId, Long sessionId, String answer) {
        if (answer == null || answer.strip().isEmpty() || answer.length() > 4000) {
            throw new BusinessException("INVALID_INTERVIEW_ANSWER", "回答长度需要在 1 到 4000 字符之间");
        }
        InterviewSession session = ownedSession(userId, sessionId);
        if ("COMPLETED".equals(session.getStatus())) {
            throw new BusinessException("INTERVIEW_COMPLETED", "面试已经结束，不能继续作答");
        }
        List<InterviewTurn> currentTurns = turns(sessionId);
        if (currentTurns.size() >= MAX_TURNS && currentTurns.stream().noneMatch(turn -> turn.getAnswerText() == null)) {
            throw new BusinessException("INTERVIEW_TURN_LIMIT", "本场面试已达到轮次上限");
        }
        InterviewTurn current = currentTurns.stream().filter(turn -> turn.getAnswerText() == null).findFirst()
                .orElseThrow(() -> new BusinessException("INTERVIEW_NO_PENDING_TURN", "本场面试没有待回答问题"));
        CandidateProfile candidate = candidateForSession(userId, session);
        JobContext job = jobContextForSession(userId, session);
        current.setAnswerText(answer.strip());
        TurnEvaluation evaluation = aiClient.call(PromptTemplates.TURN_EVALUATION,
                context(sessionId, candidate.structuredData(), job, withCurrentAnswer(currentTurns, current)),
                TurnEvaluation.class);
        current.setEvaluationData(toJson(evaluation));
        turnMapper.updateById(current);
        currentTurns = withCurrentAnswer(currentTurns, current);

        InterviewTurn next = null;
        if (!evaluation.shouldFinish() && currentTurns.size() < MAX_TURNS) {
            String nextQuestion = evaluation.nextQuestion();
            boolean followUp = evaluation.followUp();
            if (nextQuestion == null || nextQuestion.isBlank()) {
                InterviewQuestionSet nextSet = aiClient.call(PromptTemplates.INTERVIEW_QUESTIONS,
                        context(sessionId, candidate.structuredData(), job, currentTurns), InterviewQuestionSet.class);
                nextQuestion = nextSet.questions().get(0).question();
                followUp = false;
            }
            next = new InterviewTurn();
            next.setSessionId(sessionId);
            next.setTurnNo(currentTurns.size() + 1);
            next.setQuestionText(nextQuestion.strip());
            next.setFollowUp(followUp);
            turnMapper.insert(next);
        }
        return new SubmissionResult(toTurnResult(current), next == null ? null : toTurnResult(next));
    }

    @Transactional
    public SessionResult finish(Long userId, Long sessionId) {
        InterviewSession session = ownedSession(userId, sessionId);
        if ("COMPLETED".equals(session.getStatus())) {
            throw new BusinessException("INTERVIEW_COMPLETED", "面试已经结束");
        }
        List<InterviewTurn> currentTurns = turns(sessionId);
        long answered = currentTurns.stream().filter(turn -> turn.getAnswerText() != null).count();
        if (answered < MIN_ANSWERED_TURNS) {
            throw new BusinessException("INTERVIEW_NOT_ENOUGH_ANSWERS", "至少完成一轮回答后才能生成报告");
        }
        CandidateProfile candidate = candidateForSession(userId, session);
        JobContext job = jobContextForSession(userId, session);
        InterviewReportData report = aiClient.call(PromptTemplates.INTERVIEW_REPORT,
                context(sessionId, candidate.structuredData(), job, currentTurns), InterviewReportData.class);
        session.setReportData(toJson(report));
        session.setStatus("COMPLETED");
        sessionMapper.updateById(session);
        return toResult(session, currentTurns);
    }

    private Resume ownedResume(Long userId, Long resumeId) {
        Resume resume = resumeMapper.selectByIdAndUserId(resumeId, userId);
        if (resume == null) {
            throw new BusinessException("RESUME_NOT_FOUND", "简历不存在");
        }
        if (resume.getStructuredData() == null || resume.getStructuredData().isBlank()) {
            throw new BusinessException("RESUME_DATA_INCOMPLETE", "所选简历缺少可用于面试的结构化资料");
        }
        return resume;
    }

    private CandidateProfile candidateForCreate(Long userId, Long resumeId, ConversationSession conversation) {
        Long selectedResumeId = resumeId != null ? resumeId : conversation.getResumeId();
        if (selectedResumeId != null) {
            return new CandidateProfile(selectedResumeId, ownedResume(userId, selectedResumeId).getStructuredData());
        }
        return conversationCandidate(conversation);
    }

    private CandidateProfile candidateForSession(Long userId, InterviewSession session) {
        if (session.getResumeId() != null) {
            return new CandidateProfile(session.getResumeId(), ownedResume(userId, session.getResumeId()).getStructuredData());
        }
        return conversationCandidate(ownedConversation(userId, session.getConversationId()));
    }

    private ConversationSession ownedConversation(Long userId, Long conversationId) {
        if (conversationId == null || conversationMapper == null) {
            throw new BusinessException("CONVERSATION_NOT_FOUND", "准备会话不存在");
        }
        ConversationSession conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || !userId.equals(conversation.getUserId())) {
            throw new BusinessException("CONVERSATION_NOT_FOUND", "准备会话不存在");
        }
        return conversation;
    }

    private CandidateProfile conversationCandidate(ConversationSession conversation) {
        if (temporaryProfileService == null) {
            throw new BusinessException("CONVERSATION_NOT_FOUND", "准备会话不存在");
        }
        TemporaryProfileService.Profile profile = temporaryProfileService.requireInterviewProfile(conversation);
        Map<String, Object> structuredData = new LinkedHashMap<>(profile.facts());
        structuredData.put("targetRole", profile.role());
        if (profile.city() != null) {
            structuredData.put("targetCity", profile.city());
        }
        return new CandidateProfile(null, toJson(structuredData));
    }

    private JobResearchTask succeededTask(Long userId, Long taskId) {
        JobResearchTask task = taskMapper.selectById(taskId);
        if (task == null || !userId.equals(task.getUserId())) {
            throw new BusinessException("JOB_RESEARCH_NOT_FOUND", "岗位调研任务不存在");
        }
        if (!"SUCCEEDED".equals(task.getStatus())) {
            throw new BusinessException("JOB_RESEARCH_NOT_READY", "岗位调研尚未完成");
        }
        return task;
    }

    private JobMarketSummary marketSummary(Long taskId) {
        JobMarketSummary summary = summaryMapper.selectOne(new LambdaQueryWrapper<JobMarketSummary>()
                .eq(JobMarketSummary::getTaskId, taskId));
        if (summary == null) {
            throw new BusinessException("JOB_RESEARCH_NOT_READY", "岗位调研尚未完成");
        }
        return summary;
    }

    private JobContext jobContextForCreate(Long userId, Long taskId, ConversationSession conversation) {
        requireTargetRole(conversation);
        if (taskId != null) {
            succeededTask(userId, taskId);
            return researchedJobContext(conversation, marketSummary(taskId));
        }
        return directJobContext(conversation);
    }

    private JobContext jobContextForSession(Long userId, InterviewSession session) {
        ConversationSession conversation = session.getConversationId() == null
                ? null : ownedConversation(userId, session.getConversationId());
        if (session.getJobResearchTaskId() != null) {
            return researchedJobContext(conversation, marketSummary(session.getJobResearchTaskId()));
        }
        if (conversation == null) {
            throw new BusinessException("CONVERSATION_NOT_FOUND", "准备会话不存在");
        }
        requireTargetRole(conversation);
        return directJobContext(conversation);
    }

    private JobContext researchedJobContext(ConversationSession conversation, JobMarketSummary summary) {
        Map<String, Object> target = targetPosition(conversation);
        return new JobContext(target, jsonValue(summary.getSummaryData()));
    }

    private JobContext directJobContext(ConversationSession conversation) {
        Map<String, Object> target = targetPosition(conversation);
        if (temporaryProfileService != null) {
            TemporaryProfileService.MaterialContext material = temporaryProfileService.readMaterialContext(conversation);
            if (material.jobDescription() != null) {
                target.put("jobDescription", material.jobDescription());
                target.put("jobDescriptionName", material.jobDescriptionName());
            }
        }
        return new JobContext(target, null);
    }

    private Map<String, Object> targetPosition(ConversationSession conversation) {
        Map<String, Object> target = new LinkedHashMap<>();
        if (conversation != null) {
            target.put("role", conversation.getTargetRole());
            if (conversation.getCity() != null && !conversation.getCity().isBlank()) {
                target.put("city", conversation.getCity());
            }
        }
        return target;
    }

    private void requireTargetRole(ConversationSession conversation) {
        if (conversation == null || conversation.getTargetRole() == null || conversation.getTargetRole().isBlank()) {
            throw new BusinessException("INTERVIEW_TARGET_ROLE_REQUIRED", "开始面试前请先在会话中明确目标岗位");
        }
    }

    private InterviewSession ownedSession(Long userId, Long sessionId) {
        InterviewSession session = sessionMapper.selectById(sessionId);
        if (session == null || !userId.equals(session.getUserId())) {
            throw new BusinessException("INTERVIEW_NOT_FOUND", "面试不存在");
        }
        return session;
    }

    private List<InterviewTurn> turns(Long sessionId) {
        return turnMapper.selectList(new LambdaQueryWrapper<InterviewTurn>().eq(InterviewTurn::getSessionId, sessionId)
                .orderByAsc(InterviewTurn::getTurnNo));
    }

    private String context(Long sessionId, String candidateStructuredData, JobContext job,
            List<InterviewTurn> turns) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("threadId", sessionId == null ? "creating" : sessionId.toString());
        input.put("resumeStructuredData", jsonValue(candidateStructuredData));
        input.put("targetPosition", job.targetPosition());
        if (job.marketSummary() != null) {
            input.put("marketSummary", job.marketSummary());
        }
        input.put("turns", turns.stream().map(this::toTurnResult).toList());
        return toJson(input);
    }

    private Object jsonValue(String value) {
        if (value == null || value.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readTree(value);
        } catch (JsonProcessingException exception) {
            throw new BusinessException("STRUCTURED_DATA_INVALID", "面试所需的结构化资料无效");
        }
    }

    private List<InterviewTurn> withCurrentAnswer(List<InterviewTurn> turns, InterviewTurn current) {
        return turns.stream().map(turn -> turn == current || java.util.Objects.equals(turn.getId(), current.getId())
                ? current : turn).toList();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("面试结构化数据序列化失败", exception);
        }
    }

    private <T> T fromJson(String value, Class<T> type) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.readValue(value, type);
        } catch (JsonProcessingException exception) {
            throw new BusinessException("AI_OUTPUT_INVALID", "面试结构化数据无效");
        }
    }

    private SessionResult toResult(InterviewSession session, List<InterviewTurn> turns) {
        String targetRole = null;
        if (session.getConversationId() != null && conversationMapper != null) {
            ConversationSession conversation = conversationMapper.selectById(session.getConversationId());
            targetRole = conversation == null ? null : conversation.getTargetRole();
        }
        return new SessionResult(session.getId(), session.getResumeId(), session.getConversationId(),
                session.getJobResearchTaskId(), targetRole, session.getStatus(), fromJson(session.getReportData(), InterviewReportData.class),
                turns.stream().map(this::toTurnResult).toList());
    }

    private TurnResult toTurnResult(InterviewTurn turn) {
        return new TurnResult(turn.getId(), turn.getTurnNo(), turn.getQuestionText(), turn.getAnswerText(),
                Boolean.TRUE.equals(turn.getFollowUp()), fromJson(turn.getEvaluationData(), TurnEvaluation.class));
    }

    private record CandidateProfile(Long resumeId, String structuredData) { }
    private record JobContext(Map<String, Object> targetPosition, Object marketSummary) { }

    public record SessionResult(Long id, Long resumeId, Long conversationId, Long jobResearchTaskId, String targetRole, String status,
            InterviewReportData report, List<TurnResult> turns) { }
    public record TurnResult(Long id, Integer turnNo, String question, String answer, boolean followUp,
            TurnEvaluation evaluation) { }
    public record SubmissionResult(TurnResult evaluatedTurn, TurnResult nextTurn) { }
}
