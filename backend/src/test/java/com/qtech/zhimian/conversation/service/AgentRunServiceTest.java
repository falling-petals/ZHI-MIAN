package com.qtech.zhimian.conversation.service;

import com.qtech.zhimian.conversation.agent.AgentEventPublisher;
import com.qtech.zhimian.conversation.agent.DemoAgentEventSource;
import com.qtech.zhimian.conversation.agent.ReactAgentEventSource;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.conversation.web.AgentEventType;
import jakarta.validation.Validator;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.core.task.TaskExecutor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentRunServiceTest {

    @Test
    void returnsRunIdBeforeDemoStartsAndSubscriptionReleasesGate() throws Exception {
        DemoAgentEventSource demo = mock(DemoAgentEventSource.class);
        ReactAgentEventSource live = mock(ReactAgentEventSource.class);
        Environment environment = mock(Environment.class);
        when(environment.acceptsProfiles(org.springframework.core.env.Profiles.of("demo"))).thenReturn(true);
        AgentEventPublisher publisher = mock(AgentEventPublisher.class);
        ConversationRunLifecycleService lifecycle = mock(ConversationRunLifecycleService.class);
        CountDownLatch gateEntered = new CountDownLatch(1);
        CountDownLatch releaseGate = new CountDownLatch(1);
        when(publisher.awaitSubscriber(eq(42L), any(String.class), eq(Duration.ofSeconds(1))))
                .thenAnswer(invocation -> {
                    gateEntered.countDown();
                    if (!releaseGate.await(5, TimeUnit.SECONDS)) {
                        throw new AssertionError("subscriber gate was not released");
                    }
                    return true;
                });
        ExecutorService worker = Executors.newSingleThreadExecutor();
        TaskExecutor executor = worker::execute;
        try {
            AgentRunService service = new AgentRunService(demo, live, environment, executor, publisher,
                    lifecycle, Duration.ofSeconds(1));

            String runId = service.run(42L, 9L, "Research Java roles");

            assertThat(runId).startsWith("run-");
            assertThat(gateEntered.await(500, TimeUnit.MILLISECONDS)).isTrue();
            verify(publisher).awaitSubscriber(42L, runId, Duration.ofSeconds(1));
            verifyNoInteractions(demo, live);

            releaseGate.countDown();
            verify(demo, timeout(500)).run(eq(42L), eq(9L), eq(runId), eq("Research Java roles"),
                    any(AgentEventPublisher.Sink.class));
            verify(lifecycle, timeout(500)).complete(42L, runId, null);
            verifyNoInteractions(live);
        } finally {
            releaseGate.countDown();
            worker.shutdownNow();
        }
    }

    @Test
    void uncaughtDemoFailureRecordsTerminalFailureAndRestoresConversation() throws Exception {
        DemoAgentEventSource demo = mock(DemoAgentEventSource.class);
        ReactAgentEventSource live = mock(ReactAgentEventSource.class);
        Environment environment = mock(Environment.class);
        when(environment.acceptsProfiles(org.springframework.core.env.Profiles.of("demo"))).thenReturn(true);
        AgentEventPublisher publisher = mock(AgentEventPublisher.class);
        ConversationRunLifecycleService lifecycle = mock(ConversationRunLifecycleService.class);
        org.mockito.Mockito.doThrow(new IllegalStateException("demo failed")).when(demo)
                .run(eq(42L), eq(9L), eq("run-demo"), eq("Research Java roles"),
                        any(AgentEventPublisher.Sink.class));
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            AgentRunService service = new AgentRunService(demo, live, environment, worker::execute, publisher,
                    lifecycle, Duration.ZERO);

            service.run(42L, 9L, "run-demo", "Research Java roles");

            verify(lifecycle, timeout(500)).failUncaught(42L, "run-demo", null);
            verifyNoInteractions(live);
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void normalReactReturnCompletesWithoutPublishingAnotherFailure() throws Exception {
        DemoAgentEventSource demo = mock(DemoAgentEventSource.class);
        ReactAgentEventSource live = mock(ReactAgentEventSource.class);
        Environment environment = mock(Environment.class);
        when(environment.acceptsProfiles(org.springframework.core.env.Profiles.of("demo"))).thenReturn(false);
        AgentEventPublisher publisher = mock(AgentEventPublisher.class);
        ConversationRunLifecycleService lifecycle = mock(ConversationRunLifecycleService.class);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            AgentRunService service = new AgentRunService(demo, live, environment, worker::execute, publisher,
                    lifecycle, Duration.ZERO);

            service.run(42L, 9L, "run-react", "Research Java roles");

            verify(lifecycle, timeout(500)).complete(42L, "run-react", null);
            verify(lifecycle, never()).failUncaught(any(), any(), any());
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void workerRenewsAndCompletesItsDispatchLease() {
        DemoAgentEventSource demo = mock(DemoAgentEventSource.class);
        ReactAgentEventSource live = mock(ReactAgentEventSource.class);
        Environment environment = mock(Environment.class);
        when(environment.acceptsProfiles(org.springframework.core.env.Profiles.of("demo"))).thenReturn(true);
        AgentEventPublisher publisher = mock(AgentEventPublisher.class);
        ConversationRunLifecycleService lifecycle = mock(ConversationRunLifecycleService.class);
        ConversationDispatchLeaseService leases = mock(ConversationDispatchLeaseService.class);
        when(leases.renew(42L, "run-durable", "owner-a")).thenReturn(true, true);
        when(leases.heartbeatInterval()).thenReturn(Duration.ofMinutes(1));
        AgentRunService service = new AgentRunService(demo, live, environment, Runnable::run, publisher,
                lifecycle, Duration.ZERO, leases);

        service.run(42L, 9L, "run-durable", "Research Java roles", "owner-a");

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(leases, demo);
        order.verify(leases).renew(42L, "run-durable", "owner-a");
        order.verify(demo).run(eq(42L), eq(9L), eq("run-durable"), eq("Research Java roles"),
                any(AgentEventPublisher.Sink.class));
        order.verify(leases).complete(42L, "run-durable", "owner-a");
        verify(lifecycle).complete(42L, "run-durable", "owner-a");
    }

    @Test
    void failedWorkerStillCompletesItsDispatchLease() {
        DemoAgentEventSource demo = mock(DemoAgentEventSource.class);
        ReactAgentEventSource live = mock(ReactAgentEventSource.class);
        Environment environment = mock(Environment.class);
        when(environment.acceptsProfiles(org.springframework.core.env.Profiles.of("demo"))).thenReturn(true);
        AgentEventPublisher publisher = mock(AgentEventPublisher.class);
        ConversationRunLifecycleService lifecycle = mock(ConversationRunLifecycleService.class);
        ConversationDispatchLeaseService leases = mock(ConversationDispatchLeaseService.class);
        when(leases.renew(42L, "run-durable", "owner-a")).thenReturn(true, true);
        when(leases.heartbeatInterval()).thenReturn(Duration.ofMinutes(1));
        org.mockito.Mockito.doThrow(new IllegalStateException("failed"))
                .when(demo).run(eq(42L), eq(9L), eq("run-durable"), eq("Research Java roles"),
                        any(AgentEventPublisher.Sink.class));
        AgentRunService service = new AgentRunService(demo, live, environment, Runnable::run, publisher,
                lifecycle, Duration.ZERO, leases);

        service.run(42L, 9L, "run-durable", "Research Java roles", "owner-a");

        verify(lifecycle).failUncaught(42L, "run-durable", "owner-a");
        verify(leases).complete(42L, "run-durable", "owner-a");
    }

    @Test
    void heartbeatFencesAStaleWorkerFromLifecycleAndLeaseCompletion() throws Exception {
        DemoAgentEventSource demo = mock(DemoAgentEventSource.class);
        ReactAgentEventSource live = mock(ReactAgentEventSource.class);
        Environment environment = mock(Environment.class);
        when(environment.acceptsProfiles(org.springframework.core.env.Profiles.of("demo"))).thenReturn(true);
        AgentEventPublisher publisher = mock(AgentEventPublisher.class);
        ConversationRunLifecycleService lifecycle = mock(ConversationRunLifecycleService.class);
        ConversationDispatchLeaseService leases = mock(ConversationDispatchLeaseService.class);
        when(leases.heartbeatInterval()).thenReturn(Duration.ofMillis(10));
        when(leases.renew(42L, "run-durable", "owner-a")).thenReturn(true, true, false);
        CountDownLatch sourceStarted = new CountDownLatch(1);
        CountDownLatch releaseSource = new CountDownLatch(1);
        org.mockito.Mockito.doAnswer(invocation -> {
            sourceStarted.countDown();
            releaseSource.await(2, TimeUnit.SECONDS);
            return null;
        }).when(demo).run(eq(42L), eq(9L), eq("run-durable"), eq("Research Java roles"),
                any(AgentEventPublisher.Sink.class));
        ExecutorService worker = Executors.newSingleThreadExecutor();
        AgentRunService service = new AgentRunService(demo, live, environment, worker::execute, publisher,
                lifecycle, Duration.ZERO, leases);
        try {
            service.run(42L, 9L, "run-durable", "Research Java roles", "owner-a");
            assertThat(sourceStarted.await(500, TimeUnit.MILLISECONDS)).isTrue();
            verify(leases, timeout(500).times(3)).renew(42L, "run-durable", "owner-a");
            releaseSource.countDown();
            worker.shutdown();
            assertThat(worker.awaitTermination(1, TimeUnit.SECONDS)).isTrue();
            verifyNoInteractions(lifecycle);
            verify(leases, never()).complete(42L, "run-durable", "owner-a");
        } finally {
            releaseSource.countDown();
            worker.shutdownNow();
            service.shutdown();
        }
    }

    @Test
    void queuedEventComesFirstAndLeaseLossStopsFurtherSourceEvents() {
        List<AgentEvent> persisted = new ArrayList<>();
        AtomicLong sequence = new AtomicLong();
        ConversationEventStore store = mock(ConversationEventStore.class);
        given(store.appendIfLeaseOwned(eq(42L), any(AgentEvent.class), eq("owner-a"))).willAnswer(invocation -> {
            AgentEvent event = invocation.getArgument(1);
            if (sequence.get() == 2L) {
                return null;
            }
            AgentEvent stored = new AgentEvent(event.runId(), sequence.incrementAndGet(), event.type(), event.stage(),
                    event.title(), event.summary(), event.tool(), event.status(), event.payload(), event.timestamp());
            persisted.add(stored);
            return stored;
        });
        AgentEventPublisher publisher = new AgentEventPublisher(store);
        Validator validator = mock(Validator.class);
        given(validator.validate(any(com.qtech.zhimian.ai.MarketSummaryData.class))).willReturn(Set.of());
        DemoAgentEventSource demo = new DemoAgentEventSource(publisher, validator);
        ReactAgentEventSource live = mock(ReactAgentEventSource.class);
        Environment environment = mock(Environment.class);
        when(environment.acceptsProfiles(org.springframework.core.env.Profiles.of("demo"))).thenReturn(true);
        ConversationRunLifecycleService lifecycle = mock(ConversationRunLifecycleService.class);
        ConversationDispatchLeaseService leases = mock(ConversationDispatchLeaseService.class);
        when(leases.heartbeatInterval()).thenReturn(Duration.ofHours(1));
        when(leases.renew(42L, "run-durable", "owner-a")).thenReturn(true, true, true, false);
        AgentRunService service = new AgentRunService(demo, live, environment, Runnable::run, publisher,
                lifecycle, Duration.ZERO, leases);
        try {
            service.run(42L, 9L, "run-durable", "Research Java roles", "owner-a");

            assertThat(persisted).extracting(AgentEvent::title)
                    .containsExactly("岗位调研已排队", "正在准备演示样本");
            assertThat(persisted).extracting(AgentEvent::type).doesNotContain(AgentEventType.DONE);
            verifyNoInteractions(lifecycle);
            verify(leases, never()).complete(42L, "run-durable", "owner-a");
        } finally {
            service.shutdown();
        }
    }
}
