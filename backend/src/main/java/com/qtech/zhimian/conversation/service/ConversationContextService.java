package com.qtech.zhimian.conversation.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.conversation.entity.ConversationMessage;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.conversation.web.AgentEventType;
import com.qtech.zhimian.resume.entity.Resume;
import com.qtech.zhimian.resume.mapper.ResumeMapper;
import com.qtech.zhimian.job.entity.JobMarketSummary;
import com.qtech.zhimian.job.entity.JobResearchTask;
import com.qtech.zhimian.job.mapper.JobMarketSummaryMapper;
import com.qtech.zhimian.job.mapper.JobResearchTaskMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

@Service
public class ConversationContextService {
    private static final int RECENT_TURN_LIMIT = 6;

    private final ConversationSessionMapper sessionMapper;
    private final ConversationMessageMapper messageMapper;
    private final ConversationEventStore eventStore;
    private final ResumeMapper resumeMapper;
    private final TemporaryProfileService temporaryProfileService;
    private final JobResearchTaskMapper jobResearchTaskMapper;
    private final JobMarketSummaryMapper jobMarketSummaryMapper;
    private final ConversationAnalysisHistoryService analysisHistory;
    private final ObjectMapper objectMapper;

    public ConversationContextService(ConversationSessionMapper sessionMapper,
            ConversationMessageMapper messageMapper, ConversationEventStore eventStore) {
        this(sessionMapper, messageMapper, eventStore, null, null, null, null, null, new ObjectMapper());
    }

    public ConversationContextService(ConversationSessionMapper sessionMapper,
            ConversationMessageMapper messageMapper, ConversationEventStore eventStore,
            ResumeMapper resumeMapper, TemporaryProfileService temporaryProfileService) {
        this(sessionMapper, messageMapper, eventStore, resumeMapper, temporaryProfileService, null, null,
                null, new ObjectMapper());
    }

    @Autowired
    public ConversationContextService(ConversationSessionMapper sessionMapper,
            ConversationMessageMapper messageMapper, ConversationEventStore eventStore,
            ResumeMapper resumeMapper, TemporaryProfileService temporaryProfileService,
            JobResearchTaskMapper jobResearchTaskMapper, JobMarketSummaryMapper jobMarketSummaryMapper,
            ConversationAnalysisHistoryService analysisHistory, ObjectMapper objectMapper) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.eventStore = eventStore;
        this.resumeMapper = resumeMapper;
        this.temporaryProfileService = temporaryProfileService;
        this.jobResearchTaskMapper = jobResearchTaskMapper;
        this.jobMarketSummaryMapper = jobMarketSummaryMapper;
        this.analysisHistory = analysisHistory;
        this.objectMapper = objectMapper;
    }

    public TurnContext build(Long conversationId, String runId) {
        ConversationSession session = sessionMapper.selectById(conversationId);
        ConversationMessage current = messageMapper.selectByConversationIdAndRunId(conversationId, runId);
        if (session == null || current == null) {
            throw new IllegalStateException("Conversation context is unavailable");
        }

        Map<String, StringBuilder> assistantReplies = assistantReplies(conversationId);
        List<ConversationMessage> previous = messageMapper.selectByConversationIdOrdered(conversationId).stream()
                .filter(message -> "USER".equals(message.getRole()))
                .filter(message -> !runId.equals(message.getRunId()))
                .toList();
        int fromIndex = Math.max(0, previous.size() - RECENT_TURN_LIMIT);

        StringBuilder prompt = new StringBuilder();
        prompt.append("已知目标岗位：").append(valueOrMissing(session.getTargetRole())).append('\n');
        prompt.append("已知目标城市：").append(valueOrMissing(session.getCity())).append('\n');
        prompt.append("临时求职信息：")
                .append(temporaryProfileService == null
                        ? session.getTemporaryProfileJson() == null ? "{}" : session.getTemporaryProfileJson()
                        : temporaryProfileService.profileContextJson(session))
                .append('\n');
        appendAttachedMaterials(prompt, session);
        appendResearchContext(prompt, session);
        appendAnalysisContext(prompt, conversationId);
        prompt.append("\n最近对话：\n");
        for (ConversationMessage message : previous.subList(fromIndex, previous.size())) {
            prompt.append("用户：").append(message.getContent()).append('\n');
            StringBuilder assistant = assistantReplies.get(message.getRunId());
            if (assistant != null && !assistant.isEmpty()) {
                prompt.append("智面：").append(assistant).append('\n');
            }
        }
        prompt.append("\n当前用户消息：").append(current.getContent());
        return new TurnContext(prompt.toString(), current.getContent(), session.getTargetRole(), session.getCity());
    }

    private void appendAttachedMaterials(StringBuilder prompt, ConversationSession session) {
        if (resumeMapper != null && session.getResumeId() != null) {
            Resume resume = resumeMapper.selectHistoricalByIdAndUserId(session.getResumeId(), session.getUserId());
            if (resume != null) {
                prompt.append("已选简历：").append(resume.getTitle()).append('\n');
                prompt.append("简历正文：").append(resume.getRawText()).append('\n');
                if (hasText(resume.getTargetRole())) {
                    prompt.append("简历目标岗位：").append(resume.getTargetRole()).append('\n');
                }
                if (hasText(resume.getStructuredData())) {
                    prompt.append("结构化简历：").append(resume.getStructuredData()).append('\n');
                }
            }
        }
        if (temporaryProfileService != null) {
            TemporaryProfileService.MaterialContext material = temporaryProfileService.readMaterialContext(session);
            if (material.jobDescription() != null) {
                prompt.append("岗位 JD 名称：").append(valueOrMissing(material.jobDescriptionName())).append('\n');
                prompt.append("岗位 JD 正文：").append(material.jobDescription()).append('\n');
            }
        }
    }

    private void appendResearchContext(StringBuilder prompt, ConversationSession session) {
        if (jobResearchTaskMapper == null || jobMarketSummaryMapper == null
                || session.getJobResearchTaskId() == null) {
            return;
        }
        JobResearchTask task = jobResearchTaskMapper.selectById(session.getJobResearchTaskId());
        if (task == null || !session.getUserId().equals(task.getUserId()) || !"SUCCEEDED".equals(task.getStatus())) {
            return;
        }
        JobMarketSummary summary = jobMarketSummaryMapper.selectOne(new LambdaQueryWrapper<JobMarketSummary>()
                .eq(JobMarketSummary::getTaskId, task.getId()));
        if (summary == null || !hasText(summary.getSummaryData())) {
            return;
        }
        prompt.append("当前岗位调研：").append(valueOrMissing(task.getRole())).append(" / ")
                .append(valueOrMissing(task.getCity())).append('\n');
        prompt.append("岗位调研结论：").append(summary.getSummaryData()).append('\n');
    }

    private void appendAnalysisContext(StringBuilder prompt, Long conversationId) {
        if (analysisHistory == null) {
            return;
        }
        analysisHistory.latest(conversationId).ifPresent(snapshot -> {
            String label = snapshot.mode() == com.qtech.zhimian.conversation.agent.ConversationMaterialIntent.JOB_MATCH_DIAGNOSIS
                    ? "最近一次岗位匹配诊断" : "最近一次简历优化";
            try {
                prompt.append(label).append("：")
                        .append(objectMapper.writeValueAsString(snapshot.data())).append('\n');
            } catch (JsonProcessingException exception) {
                throw new IllegalStateException("Conversation analysis context cannot be serialized", exception);
            }
        });
    }

    private Map<String, StringBuilder> assistantReplies(Long conversationId) {
        Map<String, StringBuilder> replies = new LinkedHashMap<>();
        for (AgentEvent event : eventStore.listConversationEvents(conversationId)) {
            if (event.type() == AgentEventType.MESSAGE_DELTA && event.summary() != null) {
                replies.computeIfAbsent(event.runId(), ignored -> new StringBuilder()).append(event.summary());
            }
        }
        return replies;
    }

    private String valueOrMissing(String value) {
        return value == null || value.isBlank() ? "未提供" : value;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record TurnContext(String prompt, String currentMessage, String targetRole, String city) { }
}
