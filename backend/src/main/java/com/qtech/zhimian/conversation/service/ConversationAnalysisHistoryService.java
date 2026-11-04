package com.qtech.zhimian.conversation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.ai.ResumeAnalysisData;
import com.qtech.zhimian.conversation.agent.ConversationMaterialIntent;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.conversation.web.AgentEventType;
import com.qtech.zhimian.conversation.web.ConversationAnalysisResultPayload;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class ConversationAnalysisHistoryService {
    private final ConversationEventStore eventStore;
    private final ObjectMapper objectMapper;

    public ConversationAnalysisHistoryService(ConversationEventStore eventStore, ObjectMapper objectMapper) {
        this.eventStore = eventStore;
        this.objectMapper = objectMapper;
    }

    public Optional<AnalysisSnapshot> latest(Long conversationId) {
        List<AgentEvent> events = eventStore.listConversationEvents(conversationId);
        for (int index = events.size() - 1; index >= 0; index--) {
            AgentEvent event = events.get(index);
            if (event.type() != AgentEventType.RESULT_CARD || !isAnalysisStage(event.stage())) {
                continue;
            }
            try {
                ConversationAnalysisResultPayload payload = objectMapper.convertValue(event.payload(),
                        ConversationAnalysisResultPayload.class);
                if (payload.mode() != null && payload.resumeId() != null && payload.data() != null) {
                    return Optional.of(new AnalysisSnapshot(payload.analysisId(), payload.mode(), payload.resumeId(),
                            payload.jobResearchTaskId(), payload.data()));
                }
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed historical cards instead of inventing analysis context.
            }
        }
        return Optional.empty();
    }

    public boolean hasCompleted(Long conversationId, ConversationMaterialIntent mode,
            Long resumeId, Long jobResearchTaskId) {
        return latest(conversationId).filter(snapshot -> snapshot.mode() == mode
                && Objects.equals(snapshot.resumeId(), resumeId)
                && Objects.equals(snapshot.jobResearchTaskId(), jobResearchTaskId)).isPresent();
    }

    private boolean isAnalysisStage(String stage) {
        return "resume-optimization".equals(stage) || "job-match-diagnosis".equals(stage);
    }

    public record AnalysisSnapshot(Long analysisId, ConversationMaterialIntent mode, Long resumeId,
            Long jobResearchTaskId, ResumeAnalysisData data) { }
}
