package com.qtech.zhimian.conversation.service;

import com.qtech.zhimian.conversation.agent.AgentEventPublisher;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.web.AgentEventType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class ConversationRunLifecycleServiceTest {

    @Test
    void completeRestoresOnlyTheMatchingCurrentRunToActive() {
        ConversationSessionMapper sessions = mock(ConversationSessionMapper.class);
        given(sessions.markActiveIfCurrent(101L, "run-success")).willReturn(1);
        ConversationRunLifecycleService lifecycle = new ConversationRunLifecycleService(sessions,
                mock(ConversationMessageMapper.class), mock(AgentEventPublisher.class));

        lifecycle.complete(101L, "run-success");

        verify(sessions).markActiveIfCurrent(101L, "run-success");
        verify(sessions, never()).selectById(101L);
        verify(sessions, never()).updateById(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void uncaughtFailurePublishesErrorAndDoneThenRestoresActive() {
        ConversationSessionMapper sessions = mock(ConversationSessionMapper.class);
        given(sessions.markActiveIfCurrent(101L, "run-failed")).willReturn(1);
        ConversationMessageMapper messages = mock(ConversationMessageMapper.class);
        AgentEventPublisher publisher = mock(AgentEventPublisher.class);
        ConversationRunLifecycleService lifecycle = new ConversationRunLifecycleService(sessions, messages,
                publisher);

        lifecycle.failUncaught(101L, "run-failed", "owner-a");

        verify(sessions).markActiveIfCurrent(101L, "run-failed");
        verify(publisher).publishOwnedBatch(eq(101L), org.mockito.ArgumentMatchers.argThat(events ->
                events.size() == 2
                        && events.get(0).type() == AgentEventType.ERROR
                        && events.get(1).type() == AgentEventType.DONE
                        && events.stream().allMatch(event -> "run-failed".equals(event.runId()))), eq("owner-a"));
    }

    @Test
    void staleRunCompletionDoesNotPerformAnyEntityWrite() {
        ConversationSessionMapper sessions = mock(ConversationSessionMapper.class);
        given(sessions.markActiveIfCurrent(101L, "run-a")).willReturn(0);
        ConversationRunLifecycleService lifecycle = new ConversationRunLifecycleService(sessions,
                mock(ConversationMessageMapper.class), mock(AgentEventPublisher.class));

        lifecycle.complete(101L, "run-a");

        verify(sessions).markActiveIfCurrent(101L, "run-a");
        verify(sessions, never()).selectById(101L);
        verify(sessions, never()).updateById(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void staleOwnedCompletionCannotRestoreTheSession() {
        ConversationSessionMapper sessions = mock(ConversationSessionMapper.class);
        ConversationMessageMapper messages = mock(ConversationMessageMapper.class);
        given(messages.lockOwnedDispatchLease(101L, "run-a", "owner-a")).willReturn(null);
        ConversationRunLifecycleService lifecycle = new ConversationRunLifecycleService(sessions, messages,
                mock(AgentEventPublisher.class));

        lifecycle.complete(101L, "run-a", "owner-a");

        verify(sessions, never()).markActiveIfCurrent(any(), any());
    }

    @Test
    void ownedCompletionLocksTheLeaseBeforeRestoringTheSession() {
        ConversationSessionMapper sessions = mock(ConversationSessionMapper.class);
        ConversationMessageMapper messages = mock(ConversationMessageMapper.class);
        given(messages.lockOwnedDispatchLease(101L, "run-a", "owner-a")).willReturn(11L);
        ConversationRunLifecycleService lifecycle = new ConversationRunLifecycleService(sessions, messages,
                mock(AgentEventPublisher.class));

        lifecycle.complete(101L, "run-a", "owner-a");

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(messages, sessions);
        order.verify(messages).lockOwnedDispatchLease(101L, "run-a", "owner-a");
        order.verify(sessions).markActiveIfCurrent(101L, "run-a");
    }
}
