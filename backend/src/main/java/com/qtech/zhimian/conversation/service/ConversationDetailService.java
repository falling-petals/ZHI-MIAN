package com.qtech.zhimian.conversation.service;

import com.qtech.zhimian.conversation.entity.ConversationMessage;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.conversation.web.AgentEventType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Rebuilds a safe UI snapshot from persisted conversation messages and run events. */
@Service
public class ConversationDetailService {
    private final ConversationOrchestrator orchestrator;
    private final ConversationMessageMapper messageMapper;
    private final ConversationEventStore eventStore;

    public ConversationDetailService(ConversationOrchestrator orchestrator, ConversationMessageMapper messageMapper,
            ConversationEventStore eventStore) {
        this.orchestrator = orchestrator;
        this.messageMapper = messageMapper;
        this.eventStore = eventStore;
    }

    public ConversationDetail get(Long userId, Long conversationId) {
        ConversationSession session = orchestrator.requireOwnership(userId, conversationId);
        List<ConversationMessage> storedMessages = messageMapper.selectByConversationIdOrdered(conversationId);
        List<AgentEvent> events = eventStore.listConversationEvents(conversationId);
        Map<String, Long> taskIds = taskIdsByRun(storedMessages);
        return new ConversationDetail(toSession(session), restoreMessages(storedMessages, events),
                restoreActivities(events), restoreResultCards(events, taskIds));
    }

    private SessionSnapshot toSession(ConversationSession session) {
        return new SessionSnapshot(session.getId(), session.getStatus(), session.getTargetRole(), session.getCity(),
                session.getResumeId());
    }

    private List<MessageSnapshot> restoreMessages(List<ConversationMessage> storedMessages, List<AgentEvent> events) {
        List<TimelineMessage> timeline = new ArrayList<>();
        long order = 0L;
        for (ConversationMessage message : storedMessages) {
            if (!"USER".equals(message.getRole())) {
                continue;
            }
            timeline.add(new TimelineMessage(message.getTimestamp(), order++, new MessageSnapshot(message.getId(),
                    message.getRunId(), "USER", 0L, message.getIdempotencyKey(), message.getContent())));
        }

        Map<String, AssistantAccumulator> assistants = new LinkedHashMap<>();
        long assistantBaseOrder = order;
        for (AgentEvent event : events) {
            if (event.type() != AgentEventType.MESSAGE_DELTA || event.summary() == null) {
                continue;
            }
            assistants.computeIfAbsent(event.runId(), ignored ->
                    new AssistantAccumulator(event.timestamp(), assistantBaseOrder + assistants.size()))
                    .append(event.summary());
        }
        for (Map.Entry<String, AssistantAccumulator> entry : assistants.entrySet()) {
            AssistantAccumulator assistant = entry.getValue();
            timeline.add(new TimelineMessage(assistant.timestamp, assistant.order,
                    new MessageSnapshot(null, entry.getKey(), "ASSISTANT", 0L, null, assistant.content.toString())));
        }

        timeline.sort(Comparator.comparing(TimelineMessage::timestamp,
                Comparator.nullsLast(Comparator.naturalOrder())).thenComparingLong(TimelineMessage::order));
        List<MessageSnapshot> result = new ArrayList<>();
        for (int index = 0; index < timeline.size(); index++) {
            MessageSnapshot message = timeline.get(index).message();
            result.add(new MessageSnapshot(message.id(), message.runId(), message.role(), index + 1L,
                    message.clientMessageKey(), message.content()));
        }
        return List.copyOf(result);
    }

    private List<ActivitySnapshot> restoreActivities(List<AgentEvent> events) {
        return events.stream()
                .filter(event -> event.type() == AgentEventType.AGENT_STATUS
                        || event.type() == AgentEventType.TOOL_STARTED
                        || event.type() == AgentEventType.TOOL_FINISHED)
                .map(event -> new ActivitySnapshot(event.runId(), event.tool(), event.title(), event.summary(),
                        event.type() == AgentEventType.TOOL_FINISHED ? "succeeded" : "running"))
                .toList();
    }

    private List<ResultCardSnapshot> restoreResultCards(List<AgentEvent> events, Map<String, Long> taskIds) {
        return events.stream()
                .filter(event -> event.type() == AgentEventType.RESULT_CARD || event.type() == AgentEventType.ERROR)
                .map(event -> new ResultCardSnapshot(event.runId(), event.sequence(),
                        event.type() == AgentEventType.ERROR ? "run-failure" : event.stage(), event.title(),
                        event.summary(), event.payload(), taskIds.get(event.runId())))
                .toList();
    }

    private Map<String, Long> taskIdsByRun(List<ConversationMessage> messages) {
        Map<String, Long> result = new LinkedHashMap<>();
        for (ConversationMessage message : messages) {
            if ("USER".equals(message.getRole()) && message.getRunId() != null) {
                result.put(message.getRunId(), message.getJobResearchTaskId());
            }
        }
        return result;
    }

    public record ConversationDetail(SessionSnapshot session, List<MessageSnapshot> messages,
            List<ActivitySnapshot> activities, List<ResultCardSnapshot> resultCards) { }

    public record SessionSnapshot(Long sessionId, String status, String targetRole, String city, Long resumeId) { }

    public record MessageSnapshot(Long id, String runId, String role, Long sequence, String clientMessageKey,
            String content) { }

    public record ActivitySnapshot(String runId, String tool, String title, String summary, String status) { }

    public record ResultCardSnapshot(String runId, long sequence, String stage, String title, String summary,
            Object payload, Long jobResearchTaskId) { }

    private record TimelineMessage(Instant timestamp, long order, MessageSnapshot message) { }

    private static final class AssistantAccumulator {
        private final Instant timestamp;
        private final long order;
        private final StringBuilder content = new StringBuilder();

        private AssistantAccumulator(Instant timestamp, long order) {
            this.timestamp = timestamp;
            this.order = order;
        }

        private void append(String delta) {
            content.append(delta);
        }
    }
}
