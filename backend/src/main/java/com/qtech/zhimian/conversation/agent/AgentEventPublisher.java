package com.qtech.zhimian.conversation.agent;

import com.qtech.zhimian.conversation.service.ConversationEventStore;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.conversation.web.AgentEventType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class AgentEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(AgentEventPublisher.class);
    private static final int DELIVERY_THREADS = 4;
    private static final int CHANNEL_QUEUE_CAPACITY = 256;

    private final ConversationEventStore eventStore;
    private final Executor deliveryExecutor;
    private final ExecutorService ownedExecutor;
    private final ConcurrentMap<RunKey, RunChannel> channels = new ConcurrentHashMap<>();

    @Autowired
    public AgentEventPublisher(ConversationEventStore eventStore) {
        this(eventStore, createDeliveryExecutor(), true);
    }

    AgentEventPublisher(ConversationEventStore eventStore, Executor deliveryExecutor) {
        this(eventStore, deliveryExecutor, false);
    }

    private AgentEventPublisher(ConversationEventStore eventStore, Executor deliveryExecutor, boolean ownsExecutor) {
        this.eventStore = Objects.requireNonNull(eventStore, "eventStore");
        this.deliveryExecutor = Objects.requireNonNull(deliveryExecutor, "deliveryExecutor");
        this.ownedExecutor = ownsExecutor ? (ExecutorService) deliveryExecutor : null;
    }

    public AgentEvent publish(Long conversationId, AgentEvent event) {
        return publish(conversationId, event, null);
    }

    public AgentEvent publishOwned(Long conversationId, AgentEvent event, String leaseToken) {
        return publish(conversationId, event, Objects.requireNonNull(leaseToken, "leaseToken"));
    }

    public List<AgentEvent> publishBatch(Long conversationId, List<AgentEvent> events) {
        return publishBatch(conversationId, events, null);
    }

    public List<AgentEvent> publishOwnedBatch(Long conversationId, List<AgentEvent> events, String leaseToken) {
        return publishBatch(conversationId, events, Objects.requireNonNull(leaseToken, "leaseToken"));
    }

    private List<AgentEvent> publishBatch(Long conversationId, List<AgentEvent> events, String leaseToken) {
        List<AgentEvent> checkedEvents = List.copyOf(Objects.requireNonNull(events, "events"));
        if (checkedEvents.isEmpty()) {
            throw new IllegalArgumentException("events must not be empty");
        }
        String runId = checkedEvents.getFirst().runId();
        if (checkedEvents.stream().anyMatch(event -> !runId.equals(event.runId()))) {
            throw new IllegalArgumentException("events must belong to the same run");
        }
        RunKey key = new RunKey(conversationId, runId);
        RunChannel channel = channels.computeIfAbsent(key, ignored -> new RunChannel());
        synchronized (channel) {
            List<AgentEvent> persisted = leaseToken == null
                    ? eventStore.appendAll(conversationId, checkedEvents)
                    : eventStore.appendAllIfLeaseOwned(conversationId, checkedEvents, leaseToken);
            if (persisted == null) {
                throw new EventPublishingRejectedException("Conversation worker no longer owns the dispatch lease");
            }
            deliverAfterCommit(key, channel, persisted);
            return persisted;
        }
    }

    private AgentEvent publish(Long conversationId, AgentEvent event, String leaseToken) {
        Objects.requireNonNull(event, "event");
        RunKey key = new RunKey(conversationId, event.runId());
        RunChannel channel = channels.computeIfAbsent(key, ignored -> new RunChannel());
        synchronized (channel) {
            AgentEvent persisted = leaseToken == null
                    ? eventStore.append(conversationId, event)
                    : eventStore.appendIfLeaseOwned(conversationId, event, leaseToken);
            if (persisted == null) {
                throw new EventPublishingRejectedException("Conversation worker no longer owns the dispatch lease");
            }
            deliverAfterCommit(key, channel, List.of(persisted));
            return persisted;
        }
    }

    private void deliverAfterCommit(RunKey key, RunChannel channel, List<AgentEvent> persisted) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            completeDelivery(key, channel, persisted, true);
            return;
        }
        channel.markPending(persisted);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                completeDelivery(key, channel, persisted, true);
            }

            @Override
            public void afterCompletion(int status) {
                if (status != TransactionSynchronization.STATUS_COMMITTED) {
                    completeDelivery(key, channel, persisted, false);
                }
            }
        });
    }

    private void completeDelivery(RunKey key, RunChannel channel, List<AgentEvent> persisted, boolean committed) {
        synchronized (channel) {
            channel.clearPending(persisted);
            if (committed) {
                for (AgentEvent event : persisted) {
                    enqueue(key, channel, event);
                }
            }
            scheduleDrain(key, channel);
        }
    }

    private void enqueue(RunKey key, RunChannel channel, AgentEvent event) {
        if (!channel.enqueue(event)) {
            log.warn("Dropping agent event notification because run channel is full runId={} sequence={}",
                    key.runId(), event.sequence());
        }
    }

    public Subscription subscribe(Long conversationId, String runId, Consumer<AgentEvent> listener) {
        RunKey key = new RunKey(conversationId, runId);
        RunChannel channel = channels.computeIfAbsent(key, ignored -> new RunChannel());
        Consumer<AgentEvent> checkedListener = Objects.requireNonNull(listener, "listener");
        channel.listeners.add(checkedListener);
        channel.firstSubscriber.complete(null);
        return new ListenerSubscription(key, channel, checkedListener);
    }

    public boolean awaitSubscriber(Long conversationId, String runId, java.time.Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative");
        }
        RunChannel channel = channels.computeIfAbsent(new RunKey(conversationId, runId), ignored -> new RunChannel());
        if (!channel.listeners.isEmpty()) {
            return true;
        }
        try {
            channel.firstSubscriber.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
            return true;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException exception) {
            return false;
        }
    }

    public boolean hasSubscribers(Long conversationId, String runId) {
        RunChannel channel = channels.get(new RunKey(conversationId, runId));
        return channel != null && !channel.listeners.isEmpty();
    }

    private void scheduleDrain(RunKey key, RunChannel channel) {
        if (channel.draining) {
            return;
        }
        channel.draining = true;
        try {
            deliveryExecutor.execute(() -> drain(key, channel));
        } catch (RejectedExecutionException exception) {
            channel.draining = false;
            boolean terminalEventRejected = channel.events.stream()
                    .anyMatch(event -> event.type() == AgentEventType.DONE);
            channel.events.clear();
            if (terminalEventRejected) {
                channel.listeners.clear();
                channels.remove(key, channel);
            }
            log.warn("Agent event delivery executor is saturated runId={}", key.runId(), exception);
        }
    }

    private void drain(RunKey key, RunChannel channel) {
        while (true) {
            AgentEvent event;
            CopyOnWriteArraySet<Consumer<AgentEvent>> listeners;
            synchronized (channel) {
                event = channel.pollDeliverable();
                if (event == null) {
                    channel.draining = false;
                    return;
                }
                listeners = new CopyOnWriteArraySet<>(channel.listeners);
            }
            for (Consumer<AgentEvent> listener : listeners) {
                notifyListener(listener, event);
            }
            if (event.type() == AgentEventType.DONE) {
                synchronized (channel) {
                    channel.listeners.clear();
                    channel.events.clear();
                    channel.draining = false;
                    channels.remove(key, channel);
                }
                return;
            }
        }
    }

    private void notifyListener(Consumer<AgentEvent> listener, AgentEvent event) {
        try {
            listener.accept(event);
        } catch (RuntimeException exception) {
            log.warn("Agent event subscriber failed runId={} sequence={}", event.runId(), event.sequence(), exception);
        }
    }

    private static ExecutorService createDeliveryExecutor() {
        return new ThreadPoolExecutor(
                DELIVERY_THREADS,
                DELIVERY_THREADS,
                30L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(DELIVERY_THREADS * CHANNEL_QUEUE_CAPACITY),
                runnable -> {
                    Thread thread = new Thread(runnable, "zhimian-agent-event-delivery");
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    @jakarta.annotation.PreDestroy
    void shutdown() {
        if (ownedExecutor != null) {
            ownedExecutor.shutdownNow();
        }
    }

    @FunctionalInterface
    public interface Subscription extends AutoCloseable {
        @Override
        void close();
    }

    @FunctionalInterface
    public interface Sink {
        AgentEvent publish(Long conversationId, AgentEvent event);
    }

    public static final class EventPublishingRejectedException extends RuntimeException {
        public EventPublishingRejectedException(String message) {
            super(message);
        }
    }

    private record RunKey(Long conversationId, String runId) {
        private RunKey {
            Objects.requireNonNull(conversationId, "conversationId");
            Objects.requireNonNull(runId, "runId");
        }
    }

    private static final class RunChannel {
        private final ArrayDeque<AgentEvent> events = new ArrayDeque<>(CHANNEL_QUEUE_CAPACITY);
        private final TreeMap<Long, Integer> pendingSequences = new TreeMap<>();
        private final CopyOnWriteArraySet<Consumer<AgentEvent>> listeners = new CopyOnWriteArraySet<>();
        private final CompletableFuture<Void> firstSubscriber = new CompletableFuture<>();
        private boolean draining;

        private boolean enqueue(AgentEvent event) {
            if (events.size() >= CHANNEL_QUEUE_CAPACITY) {
                if (!isCritical(event.type()) || !evictLossyOrSameCriticalType(event.type())) {
                    return false;
                }
            }
            AgentEvent last = events.peekLast();
            events.addLast(event);
            if (last != null && last.sequence() > event.sequence()) {
                List<AgentEvent> ordered = new ArrayList<>(events);
                ordered.sort(java.util.Comparator.comparingLong(AgentEvent::sequence));
                events.clear();
                events.addAll(ordered);
            }
            return true;
        }

        private void markPending(List<AgentEvent> pendingEvents) {
            for (AgentEvent event : pendingEvents) {
                pendingSequences.merge(event.sequence(), 1, Integer::sum);
            }
        }

        private void clearPending(List<AgentEvent> completedEvents) {
            for (AgentEvent event : completedEvents) {
                pendingSequences.computeIfPresent(event.sequence(), (sequence, count) -> count == 1 ? null : count - 1);
            }
        }

        private AgentEvent pollDeliverable() {
            AgentEvent next = events.peekFirst();
            if (next == null
                    || (!pendingSequences.isEmpty() && next.sequence() > pendingSequences.firstKey())) {
                return null;
            }
            return events.pollFirst();
        }

        private boolean hasPendingEvents() {
            return !pendingSequences.isEmpty();
        }

        private boolean evictLossyOrSameCriticalType(AgentEventType incomingType) {
            Iterator<AgentEvent> iterator = events.iterator();
            while (iterator.hasNext()) {
                if (iterator.next().type() == incomingType) {
                    iterator.remove();
                    return true;
                }
            }
            iterator = events.iterator();
            while (iterator.hasNext()) {
                if (!isCritical(iterator.next().type())) {
                    iterator.remove();
                    return true;
                }
            }
            return false;
        }

        private boolean isCritical(AgentEventType type) {
            return type == AgentEventType.RESULT_CARD || type == AgentEventType.ERROR || type == AgentEventType.DONE;
        }
    }

    private final class ListenerSubscription implements Subscription {
        private final RunKey key;
        private final RunChannel channel;
        private final Consumer<AgentEvent> listener;
        private boolean closed;

        private ListenerSubscription(RunKey key, RunChannel channel, Consumer<AgentEvent> listener) {
            this.key = key;
            this.channel = channel;
            this.listener = listener;
        }

        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            channel.listeners.remove(listener);
            synchronized (channel) {
                if (channel.listeners.isEmpty() && channel.events.isEmpty() && !channel.draining
                        && !channel.hasPendingEvents()) {
                    channels.remove(key, channel);
                }
            }
        }
    }
}
