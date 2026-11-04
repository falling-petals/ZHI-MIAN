package com.qtech.zhimian.conversation.agent;

import com.qtech.zhimian.conversation.service.ConversationEventStore;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.conversation.web.AgentEventType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AgentEventPublisherTest {

    @Test
    void slowSubscriberDoesNotBlockPublisher() throws Exception {
        ExecutorService delivery = Executors.newSingleThreadExecutor();
        try {
            AgentEventPublisher publisher = new AgentEventPublisher(sequencedStore(), delivery);
            CountDownLatch entered = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            publisher.subscribe(42L, "run-slow", event -> {
                entered.countDown();
                awaitLatch(release);
            });

            ExecutorService caller = Executors.newSingleThreadExecutor();
            try {
                var result = caller.submit(() -> publisher.publish(42L,
                        AgentEvent.agentStatus("run-slow", 0, "start", "Starting", "Started")));
                assertThat(result.get(250, TimeUnit.MILLISECONDS).sequence()).isEqualTo(1L);
                assertThat(entered.await(1, TimeUnit.SECONDS)).isTrue();
            } finally {
                release.countDown();
                caller.shutdownNow();
            }
        } finally {
            delivery.shutdownNow();
        }
    }

    @Test
    void concurrentPublishNotifiesInPersistedSequenceOrder() throws Exception {
        ExecutorService delivery = Executors.newFixedThreadPool(2);
        ExecutorService callers = Executors.newFixedThreadPool(8);
        try {
            AgentEventPublisher publisher = new AgentEventPublisher(sequencedStore(), delivery);
            List<Long> received = Collections.synchronizedList(new ArrayList<>());
            CountDownLatch delivered = new CountDownLatch(20);
            publisher.subscribe(42L, "run-order", event -> {
                received.add(event.sequence());
                delivered.countDown();
            });

            for (int index = 0; index < 20; index++) {
                callers.submit(() -> publisher.publish(42L,
                        AgentEvent.agentStatus("run-order", 0, "work", "Working", "Working")));
            }

            callers.shutdown();
            assertThat(callers.awaitTermination(2, TimeUnit.SECONDS)).isTrue();
            assertThat(delivered.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(received).containsExactlyElementsOf(java.util.stream.LongStream.rangeClosed(1, 20).boxed().toList());
        } finally {
            callers.shutdownNow();
            delivery.shutdownNow();
        }
    }

    @Test
    void doneAutomaticallyRemovesRunSubscribers() throws Exception {
        ExecutorService delivery = Executors.newSingleThreadExecutor();
        try {
            AgentEventPublisher publisher = new AgentEventPublisher(sequencedStore(), delivery);
            CountDownLatch delivered = new CountDownLatch(1);
            publisher.subscribe(42L, "run-done", event -> delivered.countDown());

            publisher.publish(42L,
                    AgentEvent.done("run-done", 0, "complete", "Complete", "Complete", null));

            assertThat(delivered.await(1, TimeUnit.SECONDS)).isTrue();
            await().untilAsserted(() -> assertThat(publisher.hasSubscribers(42L, "run-done")).isFalse());
        } finally {
            delivery.shutdownNow();
        }
    }

    @Test
    void fullRunQueuePreservesDoneAndCleansSubscribers() throws Exception {
        ExecutorService delivery = Executors.newSingleThreadExecutor();
        try {
            AgentEventPublisher publisher = new AgentEventPublisher(sequencedStore(), delivery);
            CountDownLatch firstDeliveryEntered = new CountDownLatch(1);
            CountDownLatch releaseFirstDelivery = new CountDownLatch(1);
            CountDownLatch doneDelivered = new CountDownLatch(1);
            AtomicBoolean first = new AtomicBoolean(true);
            publisher.subscribe(42L, "run-full", event -> {
                if (first.compareAndSet(true, false)) {
                    firstDeliveryEntered.countDown();
                    awaitLatch(releaseFirstDelivery);
                }
                if (event.type() == AgentEventType.DONE) {
                    doneDelivered.countDown();
                }
            });

            publisher.publish(42L,
                    AgentEvent.agentStatus("run-full", 0, "work", "Working", "Working"));
            assertThat(firstDeliveryEntered.await(1, TimeUnit.SECONDS)).isTrue();
            for (int index = 0; index < 300; index++) {
                publisher.publish(42L,
                        AgentEvent.agentStatus("run-full", 0, "work", "Working", "Working"));
            }
            publisher.publish(42L,
                    AgentEvent.done("run-full", 0, "complete", "Complete", "Complete", null));

            releaseFirstDelivery.countDown();
            assertThat(doneDelivered.await(2, TimeUnit.SECONDS)).isTrue();
            await().untilAsserted(() -> assertThat(publisher.hasSubscribers(42L, "run-full")).isFalse());
        } finally {
            delivery.shutdownNow();
        }
    }

    @Test
    void rejectedDoneDeliveryStillCleansSubscribers() {
        Executor rejectingExecutor = task -> {
            throw new RejectedExecutionException("test rejection");
        };
        AgentEventPublisher publisher = new AgentEventPublisher(sequencedStore(), rejectingExecutor);
        publisher.subscribe(42L, "run-rejected", event -> {
        });

        publisher.publish(42L,
                AgentEvent.done("run-rejected", 0, "complete", "Complete", "Complete", null));

        assertThat(publisher.hasSubscribers(42L, "run-rejected")).isFalse();
    }

    @Test
    void fullLossyQueuePreservesResultCardBeforeDone() throws Exception {
        assertCriticalEventSurvivesFullQueue(
                "run-result",
                AgentEvent.resultCard("run-result", 0, "summary", "Market summary", "Ready", Map.of()),
                AgentEventType.RESULT_CARD);
    }

    @Test
    void fullLossyQueuePreservesErrorBeforeDone() throws Exception {
        assertCriticalEventSurvivesFullQueue(
                "run-error",
                AgentEvent.error("run-error", 0, "research", "Research unavailable", "Stopped", Map.of()),
                AgentEventType.ERROR);
    }

    @Test
    void staleOwnedEventIsRejectedBeforeItCanBeQueuedForDelivery() {
        ConversationEventStore store = mock(ConversationEventStore.class);
        given(store.appendIfLeaseOwned(eq(42L), any(AgentEvent.class), eq("owner-a"))).willReturn(null);
        AgentEventPublisher publisher = new AgentEventPublisher(store, Runnable::run);
        List<AgentEvent> received = new ArrayList<>();
        publisher.subscribe(42L, "run-stale", received::add);

        assertThatThrownBy(() -> publisher.publishOwned(42L,
                AgentEvent.done("run-stale", 0, "complete", "Done", "Done", null), "owner-a"))
                .isInstanceOf(AgentEventPublisher.EventPublishingRejectedException.class);

        assertThat(received).isEmpty();
        verify(store).appendIfLeaseOwned(eq(42L), any(AgentEvent.class), eq("owner-a"));
    }

    @Test
    void ownedTerminalBatchIsPersistedAndDeliveredInSequence() {
        ConversationEventStore store = mock(ConversationEventStore.class);
        List<AgentEvent> terminalEvents = List.of(
                AgentEvent.error("run-batch", 1, "research", "Failed", "Failed", Map.of(), null),
                AgentEvent.done("run-batch", 2, "complete", "Stopped", "Stopped", Map.of(), null));
        given(store.appendAllIfLeaseOwned(42L, terminalEvents, "owner-a")).willReturn(terminalEvents);
        AgentEventPublisher publisher = new AgentEventPublisher(store, Runnable::run);
        List<AgentEvent> received = new ArrayList<>();
        publisher.subscribe(42L, "run-batch", received::add);

        beginTestTransaction();
        try {
            assertThat(publisher.publishOwnedBatch(42L, terminalEvents, "owner-a")).isEqualTo(terminalEvents);
            assertThat(received).isEmpty();

            completeTestTransaction(TransactionSynchronization.STATUS_COMMITTED);
        } finally {
            clearTestTransaction();
        }

        assertThat(received).extracting(AgentEvent::sequence).containsExactly(1L, 2L);
    }

    @Test
    void rolledBackOwnedEventIsNeverDelivered() {
        ConversationEventStore store = mock(ConversationEventStore.class);
        AgentEvent persisted = AgentEvent.messageDelta("run-rollback", 1, "not committed");
        given(store.appendIfLeaseOwned(42L, persisted, "owner-a")).willReturn(persisted);
        AgentEventPublisher publisher = new AgentEventPublisher(store, Runnable::run);
        List<AgentEvent> received = new ArrayList<>();
        publisher.subscribe(42L, "run-rollback", received::add);

        beginTestTransaction();
        try {
            publisher.publishOwned(42L, persisted, "owner-a");
            completeTestTransaction(TransactionSynchronization.STATUS_ROLLED_BACK);
        } finally {
            clearTestTransaction();
        }

        assertThat(received).isEmpty();
    }

    @Test
    void subscriberReconnectsToPendingChannelBeforeCommit() {
        ConversationEventStore store = mock(ConversationEventStore.class);
        AgentEvent persisted = AgentEvent.messageDelta("run-reconnect", 1, "committed later");
        given(store.appendIfLeaseOwned(42L, persisted, "owner-a")).willReturn(persisted);
        AgentEventPublisher publisher = new AgentEventPublisher(store, Runnable::run);
        AgentEventPublisher.Subscription first = publisher.subscribe(42L, "run-reconnect", event -> { });
        List<AgentEvent> received = new ArrayList<>();

        beginTestTransaction();
        try {
            publisher.publishOwned(42L, persisted, "owner-a");
            first.close();
            publisher.subscribe(42L, "run-reconnect", received::add);

            completeTestTransaction(TransactionSynchronization.STATUS_COMMITTED);
        } finally {
            clearTestTransaction();
        }

        assertThat(received).containsExactly(persisted);
    }

    private void beginTestTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
    }

    private void completeTestTransaction(int status) {
        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        if (status == TransactionSynchronization.STATUS_COMMITTED) {
            synchronizations.forEach(TransactionSynchronization::afterCommit);
        }
        synchronizations.forEach(synchronization -> synchronization.afterCompletion(status));
    }

    private void clearTestTransaction() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    private void assertCriticalEventSurvivesFullQueue(String runId, AgentEvent criticalEvent,
            AgentEventType criticalType) throws Exception {
        ExecutorService delivery = Executors.newSingleThreadExecutor();
        CountDownLatch releaseFirstDelivery = new CountDownLatch(1);
        try {
            AgentEventPublisher publisher = new AgentEventPublisher(sequencedStore(), delivery);
            CountDownLatch firstDeliveryEntered = new CountDownLatch(1);
            CountDownLatch doneDelivered = new CountDownLatch(1);
            AtomicBoolean first = new AtomicBoolean(true);
            List<AgentEvent> received = Collections.synchronizedList(new ArrayList<>());
            publisher.subscribe(42L, runId, event -> {
                if (first.compareAndSet(true, false)) {
                    firstDeliveryEntered.countDown();
                    awaitLatch(releaseFirstDelivery);
                }
                received.add(event);
                if (event.type() == AgentEventType.DONE) {
                    doneDelivered.countDown();
                }
            });

            publisher.publish(42L, AgentEvent.messageDelta(runId, 0, "first"));
            assertThat(firstDeliveryEntered.await(1, TimeUnit.SECONDS)).isTrue();
            for (int index = 0; index < 300; index++) {
                publisher.publish(42L, AgentEvent.messageDelta(runId, 0, "delta"));
            }
            publisher.publish(42L, criticalEvent);
            publisher.publish(42L,
                    AgentEvent.done(runId, 0, "complete", "Complete", "Complete", null));

            releaseFirstDelivery.countDown();
            assertThat(doneDelivered.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(received).extracting(AgentEvent::type).endsWith(criticalType, AgentEventType.DONE);
            assertThat(received).extracting(AgentEvent::sequence).isSorted().doesNotHaveDuplicates();
            await().untilAsserted(() -> assertThat(publisher.hasSubscribers(42L, runId)).isFalse());
        } finally {
            releaseFirstDelivery.countDown();
            delivery.shutdownNow();
        }
    }

    private ConversationEventStore sequencedStore() {
        ConversationEventStore store = mock(ConversationEventStore.class);
        AtomicLong sequence = new AtomicLong();
        given(store.append(eq(42L), any(AgentEvent.class))).willAnswer(invocation -> {
            AgentEvent event = invocation.getArgument(1);
            return new AgentEvent(event.runId(), sequence.incrementAndGet(), event.type(), event.stage(), event.title(),
                    event.summary(), event.tool(), event.status(), event.payload(), event.timestamp());
        });
        return store;
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
