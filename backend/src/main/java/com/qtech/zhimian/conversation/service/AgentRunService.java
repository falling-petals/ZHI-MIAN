package com.qtech.zhimian.conversation.service;

import com.qtech.zhimian.conversation.agent.AgentEventPublisher;
import com.qtech.zhimian.conversation.agent.ConversationTurnAgent;
import com.qtech.zhimian.conversation.agent.ConversationTurnDecision;
import com.qtech.zhimian.conversation.agent.ConversationTurnIntent;
import com.qtech.zhimian.conversation.agent.ConversationMaterialIntent;
import com.qtech.zhimian.conversation.agent.DemoAgentEventSource;
import com.qtech.zhimian.conversation.agent.ReactAgentEventSource;
import com.qtech.zhimian.analysis.service.ResumeAnalysisService;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.conversation.web.ConversationAnalysisResultPayload;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;

@Service
public class AgentRunService {
    private static final Logger log = LoggerFactory.getLogger(AgentRunService.class);

    private final DemoAgentEventSource demoSource;
    private final ReactAgentEventSource reactSource;
    private final Environment environment;
    private final TaskExecutor taskExecutor;
    private final AgentEventPublisher publisher;
    private final ConversationRunLifecycleService lifecycleService;
    private final Duration subscriberWaitTimeout;
    private final ConversationDispatchLeaseService leaseService;
    private final ScheduledExecutorService heartbeatExecutor;
    private final ConversationTurnAgent turnAgent;
    private final ConversationContextService contextService;
    private final ConversationTurnPreparationService preparationService;
    private final ConversationResumeAnalysisRunner resumeAnalysisRunner;

    public AgentRunService(DemoAgentEventSource demoSource, ReactAgentEventSource reactSource, Environment environment,
            TaskExecutor taskExecutor, AgentEventPublisher publisher, ConversationRunLifecycleService lifecycleService,
            @Value("${zhimian.agent.subscriber-wait-timeout:PT2S}") Duration subscriberWaitTimeout) {
        this(demoSource, reactSource, environment, taskExecutor, publisher, lifecycleService, subscriberWaitTimeout,
                null, null);
    }

    @Autowired
    public AgentRunService(DemoAgentEventSource demoSource, ReactAgentEventSource reactSource, Environment environment,
            TaskExecutor taskExecutor, AgentEventPublisher publisher, ConversationRunLifecycleService lifecycleService,
            @Value("${zhimian.agent.subscriber-wait-timeout:PT2S}") Duration subscriberWaitTimeout,
            ConversationDispatchLeaseService leaseService, ConversationTurnAgent turnAgent,
            ConversationContextService contextService, ConversationTurnPreparationService preparationService,
            ConversationResumeAnalysisRunner resumeAnalysisRunner) {
        this(demoSource, reactSource, environment, taskExecutor, publisher, lifecycleService, subscriberWaitTimeout,
                leaseService, createHeartbeatExecutor(), turnAgent, contextService, preparationService,
                resumeAnalysisRunner);
    }

    AgentRunService(DemoAgentEventSource demoSource, ReactAgentEventSource reactSource, Environment environment,
            TaskExecutor taskExecutor, AgentEventPublisher publisher, ConversationRunLifecycleService lifecycleService,
            Duration subscriberWaitTimeout, ConversationDispatchLeaseService leaseService,
            ScheduledExecutorService heartbeatExecutor) {
        this(demoSource, reactSource, environment, taskExecutor, publisher, lifecycleService, subscriberWaitTimeout,
                leaseService, heartbeatExecutor, null, null, null, null);
    }

    AgentRunService(DemoAgentEventSource demoSource, ReactAgentEventSource reactSource, Environment environment,
            TaskExecutor taskExecutor, AgentEventPublisher publisher, ConversationRunLifecycleService lifecycleService,
            Duration subscriberWaitTimeout, ConversationDispatchLeaseService leaseService,
            ScheduledExecutorService heartbeatExecutor, ConversationTurnAgent turnAgent,
            ConversationContextService contextService, ConversationTurnPreparationService preparationService,
            ConversationResumeAnalysisRunner resumeAnalysisRunner) {
        this.demoSource = demoSource;
        this.reactSource = reactSource;
        this.environment = environment;
        this.taskExecutor = taskExecutor;
        this.publisher = publisher;
        this.lifecycleService = lifecycleService;
        this.subscriberWaitTimeout = subscriberWaitTimeout;
        this.leaseService = leaseService;
        this.heartbeatExecutor = heartbeatExecutor;
        this.turnAgent = turnAgent;
        this.contextService = contextService;
        this.preparationService = preparationService;
        this.resumeAnalysisRunner = resumeAnalysisRunner;
        if (subscriberWaitTimeout.isNegative()) {
            throw new IllegalArgumentException("subscriberWaitTimeout must not be negative");
        }
    }

    public String run(Long conversationId, Long jobResearchTaskId, String message) {
        String runId = "run-" + UUID.randomUUID();
        run(conversationId, jobResearchTaskId, runId, message);
        return runId;
    }

    public void run(Long conversationId, Long jobResearchTaskId, String runId, String message) {
        run(conversationId, jobResearchTaskId, runId, message, null);
    }

    public void run(Long conversationId, Long jobResearchTaskId, String runId, String message, String leaseToken) {
        Objects.requireNonNull(runId, "runId");
        taskExecutor.execute(() -> executeRun(conversationId, jobResearchTaskId, runId, message, leaseToken));
    }

    private void executeRun(Long conversationId, Long jobResearchTaskId, String runId, String message,
            String leaseToken) {
        AtomicBoolean ownsLease = new AtomicBoolean(leaseToken == null || leaseService == null);
        ScheduledFuture<?> heartbeat = null;
        if (leaseToken != null && leaseService != null) {
            ownsLease.set(leaseService.renew(conversationId, runId, leaseToken));
            if (!ownsLease.get()) {
                log.warn("Skipping stale conversation worker before start conversationId={} runId={}", conversationId,
                        runId);
                return;
            }
            long heartbeatNanos = leaseService.heartbeatInterval().toNanos();
            heartbeat = heartbeatExecutor.scheduleAtFixedRate(
                    () -> renewHeartbeat(conversationId, runId, leaseToken, ownsLease),
                    heartbeatNanos, heartbeatNanos, TimeUnit.NANOSECONDS);
        }
        try {
            boolean resumingResearch = jobResearchTaskId != null;
            publishIfOwned(conversationId, runId, leaseToken, ownsLease,
                    AgentEvent.agentStatus(runId, 0, resumingResearch ? "research" : "understanding",
                            resumingResearch ? "正在继续岗位调研" : "正在理解你的需求",
                            resumingResearch ? "正在恢复尚未完成的岗位调研。" : "智面正在结合对话上下文判断下一步。",
                            null, Instant.now()));
            if (!publisher.awaitSubscriber(conversationId, runId, subscriberWaitTimeout)) {
                log.debug("Starting agent run without a live subscriber conversationId={} runId={}", conversationId,
                        runId);
            }
            AgentEventPublisher.Sink eventSink = (eventConversationId, event) ->
                    publishIfOwned(eventConversationId, runId, leaseToken, ownsLease, event);
            Long effectiveTaskId = jobResearchTaskId;
            String effectivePrompt = message;
            if (effectiveTaskId == null) {
                ensureConversationAgentConfigured();
                ConversationContextService.TurnContext context = contextService.build(conversationId, runId);
                ConversationTurnDecision decision = turnAgent.decide(runId, context.prompt(),
                        context.currentMessage(), context.targetRole(), context.city());
                ConversationTurnPreparationService.PreparedTurn prepared =
                        preparationService.prepare(conversationId, runId, decision);
                publishReply(eventSink, conversationId, runId,
                        prepared.replyOverride() == null ? decision.reply() : prepared.replyOverride());
                if (prepared.profileReadiness() != null) {
                    eventSink.publish(conversationId, prepared.profileReadiness());
                }
                if (prepared.startsResumeAnalysis()) {
                    runResumeAnalysis(eventSink, conversationId, runId, prepared.analysisIntent());
                } else if (!prepared.startsResearch()) {
                    publishConversationDone(eventSink, conversationId, runId, decision.intent());
                } else {
                    effectiveTaskId = prepared.jobResearchTaskId();
                    effectivePrompt = prepared.researchPrompt();
                }
            }
            if (effectiveTaskId != null) {
                if (environment.acceptsProfiles(Profiles.of("demo"))) {
                    demoSource.run(conversationId, effectiveTaskId, runId, effectivePrompt, eventSink);
                } else {
                    reactSource.run(conversationId, effectiveTaskId, runId, effectivePrompt, eventSink);
                }
            }
            if (confirmOwnership(conversationId, runId, leaseToken, ownsLease)) {
                lifecycleService.complete(conversationId, runId, leaseToken);
            }
        } catch (AgentEventPublisher.EventPublishingRejectedException exception) {
            log.warn("Stopping stale conversation worker conversationId={} runId={}", conversationId, runId);
        } catch (RuntimeException exception) {
            log.warn("Conversation run failed before emitting a terminal event conversationId={} runId={}",
                    conversationId, runId, exception);
            if (confirmOwnership(conversationId, runId, leaseToken, ownsLease)) {
                try {
                    lifecycleService.failUncaught(conversationId, runId, leaseToken);
                } catch (AgentEventPublisher.EventPublishingRejectedException rejected) {
                    ownsLease.set(false);
                }
            }
        } finally {
            if (heartbeat != null) {
                heartbeat.cancel(false);
            }
            if (leaseToken != null && leaseService != null && ownsLease.get()
                    && !leaseService.complete(conversationId, runId, leaseToken)) {
                ownsLease.set(false);
            }
        }
    }

    private void ensureConversationAgentConfigured() {
        if (turnAgent == null || contextService == null || preparationService == null) {
            throw new IllegalStateException("Conversation Agent services are not configured");
        }
    }

    private void runResumeAnalysis(AgentEventPublisher.Sink eventSink, Long conversationId, String runId,
            ConversationMaterialIntent analysisIntent) {
        if (resumeAnalysisRunner == null) {
            throw new IllegalStateException("Conversation resume analysis is not configured");
        }
        boolean jobMatch = analysisIntent == ConversationMaterialIntent.JOB_MATCH_DIAGNOSIS;
        String stage = jobMatch ? "job-match-diagnosis" : "resume-optimization";
        String title = jobMatch ? "岗位匹配诊断" : "简历优化";
        String detail = jobMatch ? "正在对照岗位洞察与真实简历。" : "正在读取简历并生成可执行建议。";
        eventSink.publish(conversationId, AgentEvent.toolStarted(runId, 0, stage, "诊断中……",
                detail, "resume-analysis", Map.of("mode", analysisIntent.name()), null));
        try {
            ResumeAnalysisService.AnalysisResult result = resumeAnalysisRunner.run(conversationId, analysisIntent);
            ConversationAnalysisResultPayload payload = new ConversationAnalysisResultPayload(result.id(), analysisIntent,
                    result.resumeId(), result.jobResearchTaskId(), result.data());
            eventSink.publish(conversationId, AgentEvent.resultCard(runId, 0, stage, title,
                    jobMatch ? "已生成岗位匹配诊断。" : "已生成简历优化建议。", payload, null));
            eventSink.publish(conversationId, AgentEvent.done(runId, 0, "complete", title + "完成",
                    "诊断结果已显示在当前对话中。", Map.of("success", true), null));
        } catch (AgentEventPublisher.EventPublishingRejectedException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            String summary = exception instanceof BusinessException business
                    && "RESUME_ANALYSIS_TIMEOUT".equals(business.getCode())
                    ? business.getMessage() : "简历诊断结果解析失败，请重试";
            eventSink.publish(conversationId, AgentEvent.error(runId, 0, stage, title + "未完成",
                    summary, Map.of("errorCode", "RESUME_ANALYSIS_FAILED", "mode", analysisIntent.name()), null));
            eventSink.publish(conversationId, AgentEvent.done(runId, 0, "complete", title + "已结束",
                    "可以使用下方按钮重试。", Map.of("success", false), null));
        }
    }

    private void publishReply(AgentEventPublisher.Sink eventSink, Long conversationId, String runId, String reply) {
        List<String> chunks = replyChunks(reply);
        for (int index = 0; index < chunks.size(); index++) {
            eventSink.publish(conversationId, AgentEvent.messageDelta(runId, 0, chunks.get(index), null));
            if (index + 1 < chunks.size()) {
                paceReply(conversationId, runId);
            }
        }
    }

    private void publishConversationDone(AgentEventPublisher.Sink eventSink, Long conversationId, String runId,
            ConversationTurnIntent intent) {
        String stage = switch (intent) {
            case NEED_CONTEXT -> "clarification";
            case OUT_OF_SCOPE -> "redirect";
            default -> "complete";
        };
        String title = switch (intent) {
            case NEED_CONTEXT -> "等待你补充信息";
            case OUT_OF_SCOPE -> "已引导回求职准备";
            default -> "本轮回答完成";
        };
        eventSink.publish(conversationId, AgentEvent.done(runId, 0, stage, title,
                "你可以继续追问，智面会结合当前对话接着回答。", Map.of("intent", intent.name()), null));
    }

    private List<String> replyChunks(String reply) {
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int index = 0; index < reply.length(); index++) {
            char character = reply.charAt(index);
            current.append(character);
            if (current.length() >= 28 || "。！？；\n".indexOf(character) >= 0) {
                chunks.add(current.toString());
                current.setLength(0);
            }
        }
        if (!current.isEmpty()) {
            chunks.add(current.toString());
        }
        return chunks;
    }

    private void paceReply(Long conversationId, String runId) {
        if (!publisher.hasSubscribers(conversationId, runId)) {
            return;
        }
        try {
            Thread.sleep(45L);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private AgentEvent publishIfOwned(Long conversationId, String runId, String leaseToken,
            AtomicBoolean ownsLease, AgentEvent event) {
        if (!ownsLease.get()) {
            throw new AgentEventPublisher.EventPublishingRejectedException(
                    "Conversation worker no longer owns the dispatch lease");
        }
        try {
            return leaseToken == null
                    ? publisher.publish(conversationId, event)
                    : publisher.publishOwned(conversationId, event, leaseToken);
        } catch (AgentEventPublisher.EventPublishingRejectedException exception) {
            ownsLease.set(false);
            throw exception;
        }
    }

    private void renewHeartbeat(Long conversationId, String runId, String leaseToken, AtomicBoolean ownsLease) {
        if (!ownsLease.get()) {
            return;
        }
        try {
            if (!leaseService.renew(conversationId, runId, leaseToken)) {
                ownsLease.set(false);
                log.warn("Conversation worker lost its dispatch lease conversationId={} runId={}", conversationId,
                        runId);
            }
        } catch (RuntimeException exception) {
            log.warn("Conversation dispatch lease heartbeat failed conversationId={} runId={}", conversationId,
                    runId, exception);
        }
    }

    private boolean confirmOwnership(Long conversationId, String runId, String leaseToken,
            AtomicBoolean ownsLease) {
        if (!ownsLease.get() || leaseToken == null || leaseService == null) {
            return ownsLease.get();
        }
        boolean renewed = leaseService.renew(conversationId, runId, leaseToken);
        ownsLease.set(renewed);
        return renewed;
    }

    private static ScheduledExecutorService createHeartbeatExecutor() {
        return Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "zhimian-dispatch-lease-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
    }

    @jakarta.annotation.PreDestroy
    void shutdown() {
        if (heartbeatExecutor != null) {
            heartbeatExecutor.shutdownNow();
        }
    }
}
