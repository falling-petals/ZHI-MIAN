package com.qtech.zhimian.conversation.service;

import com.qtech.zhimian.conversation.agent.AgentEventPublisher;
import com.qtech.zhimian.conversation.agent.DemoAgentEventSource;
import com.qtech.zhimian.conversation.agent.ReactAgentEventSource;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.conversation.web.AgentEventType;
import jakarta.validation.Validator;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class ConversationRunDispatcherTest {

    @Test
    void normalCallbackAndRecoveryRetryStartOnlyTheLeaseWinner() {
        AgentRunService runService = mock(AgentRunService.class);
        ConversationSessionMapper sessions = mock(ConversationSessionMapper.class);
        ConversationDispatchLeaseService leases = mock(ConversationDispatchLeaseService.class);
        given(leases.claim(101L, "run-stable")).willReturn("owner-a", null);
        ConversationRunDispatcher dispatcher = new ConversationRunDispatcher(runService, leases);

        dispatcher.dispatch(101L, 88L, "run-stable", "开始调研");
        dispatcher.dispatch(101L, 88L, "run-stable", "开始调研");

        verify(runService).run(101L, 88L, "run-stable", "开始调研", "owner-a");
    }

    @Test
    void startupRejectionReleasesTheLeaseAndSameRunCanBeRecoveredWithoutATerminalEvent() {
        AgentRunService runService = mock(AgentRunService.class);
        ConversationSessionMapper sessions = mock(ConversationSessionMapper.class);
        ConversationDispatchLeaseService leases = mock(ConversationDispatchLeaseService.class);
        given(leases.claim(101L, "run-stable")).willReturn("owner-a", "owner-b");
        org.mockito.Mockito.doThrow(new IllegalStateException("executor rejected")).doNothing()
                .when(runService).run(eq(101L), eq(88L), eq("run-stable"), eq("开始调研"), any(String.class));
        given(leases.releaseAndRestoreSession(101L, "run-stable", "owner-a")).willReturn(true);
        ConversationRunDispatcher dispatcher = new ConversationRunDispatcher(runService, leases);

        assertThatThrownBy(() -> dispatcher.dispatch(101L, 88L, "run-stable", "开始调研"))
                .isInstanceOf(ConversationRunDispatcher.DispatchRejectedException.class);
        dispatcher.dispatch(101L, 88L, "run-stable", "开始调研");

        verify(leases).releaseAndRestoreSession(101L, "run-stable", "owner-a");
        verify(runService).run(101L, 88L, "run-stable", "开始调研", "owner-a");
        verify(runService).run(101L, 88L, "run-stable", "开始调研", "owner-b");
    }

    @Test
    void failedPostCommitDispatchAtomicallyMarksOnlyTheRejectedRunRetryable() throws Exception {
        AgentRunService runService = mock(AgentRunService.class);
        ConversationSessionMapper sessions = mock(ConversationSessionMapper.class);
        ConversationDispatchLeaseService leases = mock(ConversationDispatchLeaseService.class);
        given(leases.claim(101L, "run-stable")).willReturn("owner-a");
        org.mockito.Mockito.doThrow(new IllegalStateException("executor rejected"))
                .when(runService).run(101L, 88L, "run-stable", "开始调研", "owner-a");
        given(leases.releaseAndRestoreSession(101L, "run-stable", "owner-a")).willReturn(false);
        ConversationRunDispatcher dispatcher = new ConversationRunDispatcher(runService, leases);

        assertThatThrownBy(() -> dispatcher.dispatch(101L, 88L, "run-stable", "开始调研"))
                .isInstanceOf(ConversationRunDispatcher.DispatchRejectedException.class);

        verify(leases).releaseAndRestoreSession(101L, "run-stable", "owner-a");
        verify(sessions, never()).markActiveIfCurrent(any(), any());
        verify(sessions, never()).selectById(any());
        verify(sessions, never()).updateById(any());
    }

    @Test
    void dispatcherUsesIndependentRequiresNewTransaction() throws Exception {
        Transactional transactional = ConversationRunDispatcher.class
                .getMethod("dispatch", Long.class, Long.class, String.class, String.class)
                .getAnnotation(Transactional.class);

        assertThat(transactional).isNotNull();
        assertThat(transactional.propagation()).isEqualTo(Propagation.REQUIRES_NEW);
        assertThat(transactional.noRollbackFor())
                .containsExactly(ConversationRunDispatcher.DispatchRejectedException.class);
    }

    @Test
    void rejectedDispatchLeavesStreamEmptyUntilSameRunRecoveryIsQueued() {
        ConversationSessionMapper sessions = mock(ConversationSessionMapper.class);
        ConversationEventStore store = mock(ConversationEventStore.class);
        List<AgentEvent> persisted = new ArrayList<>();
        AtomicLong sequence = new AtomicLong();
        org.mockito.BDDMockito.given(store.appendIfLeaseOwned(eq(101L), any(), eq("owner-b")))
                .willAnswer(invocation -> {
            var event = invocation.getArgument(1, AgentEvent.class);
            var stored = new AgentEvent(event.runId(), sequence.incrementAndGet(),
                    event.type(), event.stage(), event.title(), event.summary(), event.tool(), event.status(),
                    event.payload(), event.timestamp());
            persisted.add(stored);
            return stored;
        });
        ConversationDispatchLeaseService leases = mock(ConversationDispatchLeaseService.class);
        given(leases.claim(101L, "run-stable")).willReturn("owner-a", "owner-b");
        given(leases.renew(101L, "run-stable", "owner-b")).willReturn(true);
        given(leases.complete(101L, "run-stable", "owner-b")).willReturn(true);
        given(leases.releaseAndRestoreSession(101L, "run-stable", "owner-a")).willReturn(true);
        given(leases.heartbeatInterval()).willReturn(Duration.ofHours(1));
        ConversationSession session = new ConversationSession();
        session.setId(101L);
        session.setCurrentRunId("run-stable");
        session.setStatus("RUNNING");
        given(sessions.selectById(101L)).willReturn(session);
        AgentEventPublisher publisher = new AgentEventPublisher(store);
        Validator validator = mock(Validator.class);
        given(validator.validate(any(com.qtech.zhimian.ai.MarketSummaryData.class))).willReturn(Set.of());
        DemoAgentEventSource demo = new DemoAgentEventSource(publisher, validator);
        ReactAgentEventSource live = mock(ReactAgentEventSource.class);
        org.springframework.core.env.Environment environment = mock(org.springframework.core.env.Environment.class);
        given(environment.acceptsProfiles(org.springframework.core.env.Profiles.of("demo"))).willReturn(true);
        AtomicInteger submissions = new AtomicInteger();
        org.springframework.core.task.TaskExecutor executor = task -> {
            if (submissions.getAndIncrement() == 0) {
                throw new RejectedExecutionException("executor rejected");
            }
            task.run();
        };
        AgentRunService runService = new AgentRunService(demo, live, environment, executor, publisher,
                mock(ConversationRunLifecycleService.class), Duration.ZERO, leases);
        ConversationRunDispatcher dispatcher = new ConversationRunDispatcher(runService, leases);
        try {
            assertThatThrownBy(() -> dispatcher.dispatch(101L, 88L, "run-stable", "开始调研"))
                    .isInstanceOf(ConversationRunDispatcher.DispatchRejectedException.class);

            assertThat(persisted).isEmpty();
            dispatcher.dispatch(101L, 88L, "run-stable", "开始调研");
            assertThat(persisted).extracting(AgentEvent::title).startsWith("岗位调研已排队");
            assertThat(persisted).extracting(AgentEvent::type).contains(AgentEventType.DONE);
        } finally {
            runService.shutdown();
        }
    }
}
