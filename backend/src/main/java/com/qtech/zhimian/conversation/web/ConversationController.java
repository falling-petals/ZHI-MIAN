package com.qtech.zhimian.conversation.web;

import com.qtech.zhimian.auth.security.CurrentUser;
import com.qtech.zhimian.common.api.ApiResponse;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.conversation.agent.AgentEventPublisher;
import com.qtech.zhimian.conversation.service.ConversationDetailService;
import com.qtech.zhimian.conversation.service.ConversationCommandService;
import com.qtech.zhimian.conversation.service.ConversationEventStore;
import com.qtech.zhimian.conversation.service.ConversationOrchestrator;
import com.qtech.zhimian.resume.service.ResumeService;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.http.MediaType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/conversations")
public class ConversationController {
    private static final long SSE_TIMEOUT_MILLIS = 0L;
    private static final long KEEP_ALIVE_SECONDS = 15L;

    private final ConversationOrchestrator orchestrator;
    private final ConversationEventStore eventStore;
    private final AgentEventPublisher publisher;
    private final ConversationDetailService detailService;
    private final ConversationCommandService commandService;
    private final ScheduledExecutorService keepAliveExecutor;

    public ConversationController(ConversationOrchestrator orchestrator, ConversationEventStore eventStore,
            AgentEventPublisher publisher, ConversationDetailService detailService) {
        this(orchestrator, eventStore, publisher, detailService, null,
                Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "zhimian-conversation-sse-keepalive");
            thread.setDaemon(true);
            return thread;
        }));
    }

    @Autowired
    public ConversationController(ConversationOrchestrator orchestrator, ConversationEventStore eventStore,
            AgentEventPublisher publisher, ConversationDetailService detailService,
            ConversationCommandService commandService) {
        this(orchestrator, eventStore, publisher, detailService, commandService,
                Executors.newSingleThreadScheduledExecutor(runnable -> {
                    Thread thread = new Thread(runnable, "zhimian-conversation-sse-keepalive");
                    thread.setDaemon(true);
                    return thread;
                }));
    }

    ConversationController(ConversationOrchestrator orchestrator, ConversationEventStore eventStore,
            AgentEventPublisher publisher, ConversationDetailService detailService,
            ConversationCommandService commandService, ScheduledExecutorService keepAliveExecutor) {
        this.orchestrator = orchestrator;
        this.eventStore = eventStore;
        this.publisher = publisher;
        this.detailService = detailService;
        this.commandService = commandService;
        this.keepAliveExecutor = keepAliveExecutor;
    }

    @PostMapping
    public ApiResponse<ConversationOrchestrator.ConversationResult> create(@AuthenticationPrincipal CurrentUser user,
            @Valid @RequestBody CreateConversationRequest request) {
        return success(orchestrator.create(user.id(), new ConversationOrchestrator.CreateCommand(request.message(),
                request.resumeId(), request.jobDescription(), request.jobDescriptionName(),
                request.jobResearchTaskId(), request.idempotencyKey())));
    }

    @GetMapping
    public ApiResponse<ConversationOrchestrator.ConversationPage> list(
            @AuthenticationPrincipal CurrentUser user,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String cursor) {
        return success(orchestrator.list(user.id(), limit, cursor));
    }

    @PostMapping("/{conversationId}/messages")
    public ApiResponse<ConversationOrchestrator.RunResult> sendMessage(@AuthenticationPrincipal CurrentUser user,
            @PathVariable Long conversationId, @Valid @RequestBody SendConversationMessageRequest request) {
        return success(orchestrator.sendMessage(user.id(), conversationId,
                new ConversationOrchestrator.SendCommand(request.message(), request.resumeId(),
                        request.jobDescription(), request.jobDescriptionName(), request.jobResearchTaskId(),
                        request.idempotencyKey())));
    }

    @PostMapping("/{conversationId}/runs/{runId}/cancel")
    public ApiResponse<Void> cancel(@AuthenticationPrincipal CurrentUser user, @PathVariable Long conversationId,
            @PathVariable String runId) {
        commandService.cancel(user.id(), conversationId, runId);
        return success(null);
    }

    @PatchMapping("/{conversationId}/messages/{messageId}")
    public ApiResponse<ConversationOrchestrator.RunResult> editLatest(
            @AuthenticationPrincipal CurrentUser user, @PathVariable Long conversationId,
            @PathVariable Long messageId, @Valid @RequestBody EditLatestMessageRequest request) {
        return success(commandService.editLatest(user.id(), conversationId, messageId,
                request.message(), request.idempotencyKey()));
    }

    @GetMapping("/{conversationId}")
    public ApiResponse<ConversationDetailService.ConversationDetail> get(@AuthenticationPrincipal CurrentUser user,
            @PathVariable Long conversationId) {
        return success(detailService.get(user.id(), conversationId));
    }

    @PostMapping("/{conversationId}/temporary-profile/save")
    public ApiResponse<ResumeService.ResumeResult> saveTemporaryProfile(
            @AuthenticationPrincipal CurrentUser user, @PathVariable Long conversationId,
            @Valid @RequestBody SaveTemporaryProfileRequest request) {
        return success(orchestrator.saveTemporaryProfile(user.id(), conversationId, request));
    }

    @DeleteMapping("/{conversationId}/temporary-profile")
    public ApiResponse<Void> discardTemporaryProfile(@AuthenticationPrincipal CurrentUser user,
            @PathVariable Long conversationId) {
        orchestrator.discardTemporaryProfile(user.id(), conversationId);
        return success(null);
    }

    @GetMapping(value = "/{conversationId}/runs/{runId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@AuthenticationPrincipal CurrentUser user, @PathVariable Long conversationId,
            @PathVariable String runId,
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {
        long lastSequence = parseLastEventId(lastEventId);
        orchestrator.requireOwnership(user.id(), conversationId);
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MILLIS);
        ReplayBuffer buffer = new ReplayBuffer(emitter, lastSequence);
        AgentEventPublisher.Subscription subscription = publisher.subscribe(conversationId, runId, buffer::accept);
        ScheduledFuture<?> keepAlive = keepAliveExecutor.scheduleAtFixedRate(() -> sendKeepAlive(emitter),
                KEEP_ALIVE_SECONDS, KEEP_ALIVE_SECONDS, TimeUnit.SECONDS);
        AtomicBoolean closed = new AtomicBoolean();
        Runnable close = () -> {
            if (closed.compareAndSet(false, true)) {
                keepAlive.cancel(true);
                subscription.close();
            }
        };
        emitter.onCompletion(close);
        emitter.onTimeout(close);
        emitter.onError(error -> close.run());
        buffer.onDone(() -> {
            close.run();
            emitter.complete();
        });
        List<AgentEvent> replay = eventStore.replay(conversationId, runId, lastSequence);
        try {
            buffer.finishReplay(replay);
        } catch (IOException exception) {
            close.run();
            emitter.completeWithError(exception);
        }
        return emitter;
    }

    private void sendKeepAlive(SseEmitter emitter) {
        try {
            emitter.send(SseEmitter.event().comment("keep-alive"));
        } catch (IOException | IllegalStateException exception) {
            emitter.complete();
        }
    }

    private long parseLastEventId(String value) {
        if (value == null || value.isBlank()) {
            return 0L;
        }
        try {
            long sequence = Long.parseLong(value);
            if (sequence < 0) {
                throw new NumberFormatException("negative");
            }
            return sequence;
        } catch (NumberFormatException exception) {
            throw new BusinessException("VALIDATION_ERROR", "Invalid Last-Event-ID");
        }
    }

    private <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>("SUCCESS", "Success", data);
    }

    @jakarta.annotation.PreDestroy
    void shutdown() {
        keepAliveExecutor.shutdownNow();
    }

    private static final class ReplayBuffer {
        private final SseEmitter emitter;
        private final List<AgentEvent> buffered = new ArrayList<>();
        private long lastSequence;
        private boolean replaying = true;
        private Runnable done = () -> { };

        private ReplayBuffer(SseEmitter emitter, long lastSequence) {
            this.emitter = emitter;
            this.lastSequence = lastSequence;
        }

        synchronized void accept(AgentEvent event) {
            if (replaying) {
                buffered.add(event);
                return;
            }
            send(event);
        }

        synchronized void finishReplay(List<AgentEvent> replay) throws IOException {
            List<AgentEvent> ordered = new ArrayList<>(replay);
            ordered.addAll(buffered);
            buffered.clear();
            ordered.sort(Comparator.comparingLong(AgentEvent::sequence));
            replaying = false;
            for (AgentEvent event : ordered) {
                send(event);
            }
        }

        synchronized void onDone(Runnable done) {
            this.done = done;
        }

        private void send(AgentEvent event) {
            if (event.sequence() <= lastSequence) {
                return;
            }
            try {
                emitter.send(SseEmitter.event().id(Long.toString(event.sequence())).name(event.type().name()).data(event));
                lastSequence = event.sequence();
                if (event.type() == AgentEventType.DONE) {
                    done.run();
                }
            } catch (IOException exception) {
                emitter.completeWithError(exception);
            }
        }
    }
}
