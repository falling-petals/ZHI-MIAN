package com.qtech.zhimian.conversation.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.conversation.entity.AgentRunEvent;
import com.qtech.zhimian.conversation.mapper.AgentRunEventMapper;
import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.conversation.web.AgentEventStatus;
import com.qtech.zhimian.conversation.web.AgentEventType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConversationEventStore {
    private final ConversationSessionMapper sessionMapper;
    private final ConversationMessageMapper messageMapper;
    private final AgentRunEventMapper eventMapper;
    private final ObjectMapper objectMapper;

    public ConversationEventStore(ConversationSessionMapper sessionMapper, AgentRunEventMapper eventMapper,
            ObjectMapper objectMapper) {
        this(sessionMapper, null, eventMapper, objectMapper);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ConversationEventStore(ConversationSessionMapper sessionMapper, ConversationMessageMapper messageMapper,
            AgentRunEventMapper eventMapper, ObjectMapper objectMapper) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.eventMapper = eventMapper;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public AgentEvent append(Long conversationId, AgentEvent event) {
        Long lockedConversationId = sessionMapper.lockById(conversationId);
        if (lockedConversationId == null) {
            throw new BusinessException("CONVERSATION_NOT_FOUND", "Conversation does not exist");
        }
        return appendAllAfterLock(conversationId, List.of(event)).getFirst();
    }

    @Transactional
    public List<AgentEvent> appendAll(Long conversationId, List<AgentEvent> events) {
        List<AgentEvent> checkedEvents = checkedBatch(events);
        Long lockedConversationId = sessionMapper.lockById(conversationId);
        if (lockedConversationId == null) {
            throw new BusinessException("CONVERSATION_NOT_FOUND", "Conversation does not exist");
        }
        return appendAllAfterLock(conversationId, checkedEvents);
    }

    @Transactional
    public AgentEvent appendIfLeaseOwned(Long conversationId, AgentEvent event, String leaseToken) {
        if (messageMapper == null
                || messageMapper.lockOwnedDispatchLease(conversationId, event.runId(), leaseToken) == null) {
            return null;
        }
        return appendAllAfterLock(conversationId, List.of(event)).getFirst();
    }

    @Transactional
    public List<AgentEvent> appendAllIfLeaseOwned(Long conversationId, List<AgentEvent> events, String leaseToken) {
        List<AgentEvent> checkedEvents = checkedBatch(events);
        if (messageMapper == null
                || messageMapper.lockOwnedDispatchLease(conversationId, checkedEvents.getFirst().runId(),
                        leaseToken) == null) {
            return null;
        }
        return appendAllAfterLock(conversationId, checkedEvents);
    }

    private List<AgentEvent> appendAllAfterLock(Long conversationId, List<AgentEvent> events) {
        Long lastSequence = eventMapper.selectLastSequenceForUpdate(conversationId, events.getFirst().runId());
        long sequence = lastSequence == null ? 1L : lastSequence + 1L;
        List<AgentEvent> persistedEvents = new ArrayList<>(events.size());
        for (AgentEvent event : events) {
            AgentEvent persisted = withSequence(event, sequence++);
            try {
                eventMapper.insert(toEntity(conversationId, persisted));
            } catch (DuplicateKeyException exception) {
                throw new BusinessException("AGENT_EVENT_DUPLICATE", "Agent event sequence already exists");
            }
            persistedEvents.add(persisted);
        }
        return List.copyOf(persistedEvents);
    }

    private List<AgentEvent> checkedBatch(List<AgentEvent> events) {
        List<AgentEvent> checkedEvents = List.copyOf(Objects.requireNonNull(events, "events"));
        if (checkedEvents.isEmpty()) {
            throw new IllegalArgumentException("events must not be empty");
        }
        String runId = checkedEvents.getFirst().runId();
        if (checkedEvents.stream().anyMatch(event -> !runId.equals(event.runId()))) {
            throw new IllegalArgumentException("events must belong to the same run");
        }
        return checkedEvents;
    }

    public List<AgentEvent> replay(Long conversationId, String runId, long lastSequence) {
        return eventMapper.selectAfterSequence(conversationId, runId, lastSequence).stream()
                .filter(entity -> conversationId.equals(entity.getConversationId()))
                .filter(entity -> runId.equals(entity.getRunId()))
                .filter(entity -> entity.getSequenceNo() > lastSequence)
                .sorted(Comparator.comparingLong(AgentRunEvent::getSequenceNo))
                .map(this::fromEntity)
                .toList();
    }

    public List<AgentEvent> listConversationEvents(Long conversationId) {
        return eventMapper.selectByConversationIdOrdered(conversationId).stream()
                .filter(entity -> conversationId.equals(entity.getConversationId()))
                .map(this::fromEntity)
                .toList();
    }

    private AgentRunEvent toEntity(Long conversationId, AgentEvent event) {
        AgentRunEvent entity = new AgentRunEvent();
        entity.setConversationId(conversationId);
        entity.setRunId(event.runId());
        entity.setSequenceNo(event.sequence());
        entity.setType(event.type().name());
        entity.setStage(event.stage());
        entity.setTitle(event.title());
        entity.setSummary(event.summary());
        entity.setTool(event.tool());
        entity.setStatus(event.status().name());
        entity.setPayload(toJson(event.payload()));
        entity.setTimestamp(event.timestamp());
        return entity;
    }

    private AgentEvent fromEntity(AgentRunEvent entity) {
        return new AgentEvent(entity.getRunId(), entity.getSequenceNo(), AgentEventType.valueOf(entity.getType()),
                entity.getStage(), entity.getTitle(), entity.getSummary(), entity.getTool(),
                AgentEventStatus.valueOf(entity.getStatus()), fromJson(entity.getPayload()), entity.getTimestamp());
    }

    private AgentEvent withSequence(AgentEvent event, long sequence) {
        return new AgentEvent(event.runId(), sequence, event.type(), event.stage(), event.title(), event.summary(),
                event.tool(), event.status(), event.payload(), event.timestamp());
    }

    private String toJson(Object payload) {
        if (payload == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Agent event payload cannot be serialized", exception);
        }
    }

    private Object fromJson(String payload) {
        if (payload == null) {
            return null;
        }
        try {
            return objectMapper.readValue(payload, Object.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored agent event payload is invalid", exception);
        }
    }
}
