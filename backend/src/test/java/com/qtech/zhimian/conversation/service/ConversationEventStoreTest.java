package com.qtech.zhimian.conversation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.conversation.entity.AgentRunEvent;
import com.qtech.zhimian.conversation.mapper.AgentRunEventMapper;
import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import com.qtech.zhimian.conversation.web.AgentEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ConversationEventStoreTest {

    @Mock private ConversationSessionMapper sessionMapper;
    @Mock private ConversationMessageMapper messageMapper;
    @Mock private AgentRunEventMapper eventMapper;

    @Test
    void appendAssignsMonotonicallyIncreasingSequencePerRun() {
        given(sessionMapper.lockById(7L)).willReturn(7L);
        given(eventMapper.selectLastSequenceForUpdate(7L, "run-1")).willReturn(4L, 5L);
        ConversationEventStore store = new ConversationEventStore(sessionMapper, eventMapper, new ObjectMapper());
        Instant timestamp = Instant.parse("2026-07-19T08:00:00Z");

        AgentEvent first = store.append(7L,
                AgentEvent.messageDelta("run-1", 0, "first", null, timestamp));
        AgentEvent second = store.append(7L,
                AgentEvent.messageDelta("run-1", 0, "second", null, timestamp.plusSeconds(1)));

        assertThat(first.sequence()).isEqualTo(5L);
        assertThat(second.sequence()).isEqualTo(6L);
        ArgumentCaptor<AgentRunEvent> captor = ArgumentCaptor.forClass(AgentRunEvent.class);
        verify(eventMapper, org.mockito.Mockito.times(2)).insert(captor.capture());
        assertThat(captor.getAllValues()).extracting(AgentRunEvent::getSequenceNo)
                .containsExactly(5L, 6L);
        InOrder order = inOrder(sessionMapper, eventMapper);
        order.verify(sessionMapper).lockById(7L);
        order.verify(eventMapper).selectLastSequenceForUpdate(7L, "run-1");
        order.verify(eventMapper).insert(any(AgentRunEvent.class));
        order.verify(sessionMapper).lockById(7L);
        order.verify(eventMapper).selectLastSequenceForUpdate(7L, "run-1");
    }

    @Test
    void appendTranslatesDuplicateRunSequenceToBusinessException() {
        given(sessionMapper.lockById(7L)).willReturn(7L);
        given(eventMapper.selectLastSequenceForUpdate(7L, "run-1")).willReturn(4L);
        given(eventMapper.insert(any(AgentRunEvent.class)))
                .willThrow(new DuplicateKeyException("duplicate run sequence"));
        ConversationEventStore store = new ConversationEventStore(sessionMapper, eventMapper, new ObjectMapper());

        assertThatThrownBy(() -> store.append(7L,
                AgentEvent.messageDelta("run-1", 0, "duplicate")))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo("AGENT_EVENT_DUPLICATE"));
    }

    @Test
    void appendRejectsMissingConversationBeforeSequenceAllocation() {
        given(sessionMapper.lockById(404L)).willReturn(null);
        ConversationEventStore store = new ConversationEventStore(sessionMapper, eventMapper, new ObjectMapper());

        assertThatThrownBy(() -> store.append(404L,
                AgentEvent.messageDelta("run-1", 0, "missing")))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo("CONVERSATION_NOT_FOUND"));
        verify(eventMapper, never()).selectLastSequenceForUpdate(any(), any());
    }

    @Test
    void appendRejectsReusingRunIdInAnotherConversation() {
        given(sessionMapper.lockById(7L)).willReturn(7L);
        given(sessionMapper.lockById(8L)).willReturn(8L);
        given(eventMapper.selectLastSequenceForUpdate(7L, "run-1")).willReturn(null);
        given(eventMapper.selectLastSequenceForUpdate(8L, "run-1")).willReturn(null);
        given(eventMapper.insert(any(AgentRunEvent.class))).willReturn(1)
                .willThrow(new DuplicateKeyException("global run sequence collision"));
        ConversationEventStore store = new ConversationEventStore(sessionMapper, eventMapper, new ObjectMapper());

        assertThat(store.append(7L, AgentEvent.messageDelta("run-1", 0, "first")).sequence()).isEqualTo(1L);
        assertThatThrownBy(() -> store.append(8L, AgentEvent.messageDelta("run-1", 0, "cross conversation")))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo("AGENT_EVENT_DUPLICATE"));
        verify(eventMapper).selectLastSequenceForUpdate(7L, "run-1");
        verify(eventMapper).selectLastSequenceForUpdate(8L, "run-1");
    }

    @Test
    void appendIfLeaseOwnedLocksTheLeaseBeforeAllocatingASequence() {
        given(messageMapper.lockOwnedDispatchLease(7L, "run-1", "owner-a")).willReturn(11L);
        given(eventMapper.selectLastSequenceForUpdate(7L, "run-1")).willReturn(4L);
        ConversationEventStore store = new ConversationEventStore(sessionMapper, messageMapper, eventMapper,
                new ObjectMapper());

        AgentEvent persisted = store.appendIfLeaseOwned(7L,
                AgentEvent.messageDelta("run-1", 0, "owned"), "owner-a");

        assertThat(persisted.sequence()).isEqualTo(5L);
        InOrder order = inOrder(messageMapper, eventMapper);
        order.verify(messageMapper).lockOwnedDispatchLease(7L, "run-1", "owner-a");
        order.verify(eventMapper).selectLastSequenceForUpdate(7L, "run-1");
        order.verify(eventMapper).insert(any(AgentRunEvent.class));
        verify(sessionMapper, never()).lockById(any());
    }

    @Test
    void staleLeaseCannotAppendOrdinaryOrDoneEvents() {
        given(messageMapper.lockOwnedDispatchLease(7L, "run-1", "owner-a")).willReturn(null);
        ConversationEventStore store = new ConversationEventStore(sessionMapper, messageMapper, eventMapper,
                new ObjectMapper());

        assertThat(store.appendIfLeaseOwned(7L,
                AgentEvent.messageDelta("run-1", 0, "stale"), "owner-a")).isNull();
        assertThat(store.appendIfLeaseOwned(7L,
                AgentEvent.done("run-1", 0, "complete", "Done", "Done", null), "owner-a")).isNull();
        assertThat(store.appendAllIfLeaseOwned(7L, List.of(
                AgentEvent.error("run-1", 0, "research", "Failed", "Failed", Map.of(), Instant.now()),
                AgentEvent.done("run-1", 0, "complete", "Stopped", "Stopped", Map.of(), Instant.now())),
                "owner-a")).isNull();

        verify(eventMapper, never()).selectLastSequenceForUpdate(any(), any());
        verify(eventMapper, never()).insert(any());
    }

    @Test
    void ownedTerminalBatchLocksTheLeaseOnceAndAllocatesConsecutiveSequences() {
        given(messageMapper.lockOwnedDispatchLease(7L, "run-1", "owner-a")).willReturn(11L);
        given(eventMapper.selectLastSequenceForUpdate(7L, "run-1")).willReturn(4L);
        ConversationEventStore store = new ConversationEventStore(sessionMapper, messageMapper, eventMapper,
                new ObjectMapper());

        List<AgentEvent> persisted = store.appendAllIfLeaseOwned(7L, List.of(
                AgentEvent.error("run-1", 0, "research", "Failed", "Failed", Map.of(), Instant.now()),
                AgentEvent.done("run-1", 0, "complete", "Stopped", "Stopped", Map.of(), Instant.now())), "owner-a");

        assertThat(persisted).extracting(AgentEvent::sequence).containsExactly(5L, 6L);
        verify(messageMapper).lockOwnedDispatchLease(7L, "run-1", "owner-a");
        verify(eventMapper).selectLastSequenceForUpdate(7L, "run-1");
        verify(eventMapper, org.mockito.Mockito.times(2)).insert(any(AgentRunEvent.class));
    }

    @Test
    void replayReturnsOnlyScopedConversationEventsAfterLastSequenceInAscendingOrder() {
        given(eventMapper.selectAfterSequence(7L, "run-1", 2L)).willReturn(List.of(
                eventEntity(7L, "run-1", 4L),
                eventEntity(8L, "run-1", 9L),
                eventEntity(7L, "run-2", 9L),
                eventEntity(7L, "run-1", 2L),
                eventEntity(7L, "run-1", 3L)));
        ConversationEventStore store = new ConversationEventStore(sessionMapper, eventMapper, new ObjectMapper());

        List<AgentEvent> replayed = store.replay(7L, "run-1", 2L);

        assertThat(replayed).extracting(AgentEvent::sequence).containsExactly(3L, 4L);
        verify(eventMapper).selectAfterSequence(7L, "run-1", 2L);
    }

    private AgentRunEvent eventEntity(Long conversationId, String runId, long sequence) {
        AgentRunEvent entity = new AgentRunEvent();
        entity.setConversationId(conversationId);
        entity.setRunId(runId);
        entity.setSequenceNo(sequence);
        entity.setType("MESSAGE_DELTA");
        entity.setSummary("event-" + sequence);
        entity.setStatus("RUNNING");
        entity.setTimestamp(Instant.parse("2026-07-19T08:00:00Z").plusSeconds(sequence));
        return entity;
    }
}
