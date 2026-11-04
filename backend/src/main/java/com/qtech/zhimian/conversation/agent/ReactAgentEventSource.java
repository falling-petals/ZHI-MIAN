package com.qtech.zhimian.conversation.agent;

import com.alibaba.cloud.ai.graph.NodeOutput;
import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.exception.GraphRunnerException;
import com.alibaba.cloud.ai.graph.streaming.OutputType;
import com.alibaba.cloud.ai.graph.streaming.StreamingOutput;
import com.qtech.zhimian.ai.MarketSummaryData;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.job.service.JobResearchService;
import jakarta.validation.Validator;
import java.util.Map;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

@Component
public class ReactAgentEventSource {
    private static final Logger log = LoggerFactory.getLogger(ReactAgentEventSource.class);
    private static final String MODE = "live";

    private final NodeStream nodeStream;
    private final AgentEventPublisher publisher;
    private final Validator validator;
    private final Duration streamTimeout;
    private final ResultPersister resultPersister;
    private final FailurePersister failurePersister;
    private final BeanOutputConverter<MarketSummaryData> outputConverter =
            new BeanOutputConverter<>(MarketSummaryData.class);

    @org.springframework.beans.factory.annotation.Autowired
    public ReactAgentEventSource(ConversationAgentFactory agentFactory, AgentEventPublisher publisher,
            Validator validator,
            @org.springframework.beans.factory.annotation.Value("${zhimian.agent.stream-timeout:PT2M}") Duration streamTimeout,
            JobResearchService jobResearchService) {
        this((taskId, prompt, config) -> agentFactory.create(taskId)
                        .stream(UserMessage.builder().text(prompt).build(), config),
                publisher, validator, streamTimeout, jobResearchService::completeAgentResult,
                jobResearchService::failAgentResult);
    }

    ReactAgentEventSource(NodeStream nodeStream, AgentEventPublisher publisher, Validator validator) {
        this(nodeStream, publisher, validator, Duration.ofMinutes(2), (taskId, summary) -> { },
                (taskId, reason) -> { });
    }

    ReactAgentEventSource(NodeStream nodeStream, AgentEventPublisher publisher, Validator validator,
            Duration streamTimeout) {
        this(nodeStream, publisher, validator, streamTimeout, (taskId, summary) -> { },
                (taskId, reason) -> { });
    }

    ReactAgentEventSource(NodeStream nodeStream, AgentEventPublisher publisher, Validator validator,
            Duration streamTimeout, ResultPersister resultPersister) {
        this(nodeStream, publisher, validator, streamTimeout, resultPersister, (taskId, reason) -> { });
    }

    ReactAgentEventSource(NodeStream nodeStream, AgentEventPublisher publisher, Validator validator,
            Duration streamTimeout, ResultPersister resultPersister, FailurePersister failurePersister) {
        this.nodeStream = nodeStream;
        this.publisher = publisher;
        this.validator = validator;
        this.streamTimeout = Objects.requireNonNull(streamTimeout, "streamTimeout");
        this.resultPersister = resultPersister;
        this.failurePersister = failurePersister;
        if (streamTimeout.isZero() || streamTimeout.isNegative()) {
            throw new IllegalArgumentException("streamTimeout must be positive");
        }
    }

    public void run(Long conversationId, Long jobResearchTaskId, String runId, String prompt) {
        run(conversationId, jobResearchTaskId, runId, prompt, publisher::publish);
    }

    public void run(Long conversationId, Long jobResearchTaskId, String runId, String prompt,
            AgentEventPublisher.Sink eventSink) {
        AtomicBoolean terminalEventPublished = new AtomicBoolean();
        publish(eventSink, conversationId, AgentEvent.toolStarted(runId, 0, "research", "调研中……",
                "正在收集并归纳公开岗位信息。", "job-research", Map.of("mode", MODE), null));
        RunnableConfig config = RunnableConfig.builder()
                .threadId(runId)
                .mergeReasoningContent(false)
                .build();
        try {
            nodeStream.stream(jobResearchTaskId, prompt, config)
                    .doOnNext(output -> mapOutput(eventSink, conversationId, jobResearchTaskId, runId, output,
                            terminalEventPublished))
                    .blockLast(streamTimeout);
            if (!terminalEventPublished.get()) {
                throw new IllegalStateException("Agent stream ended without a final node");
            }
        } catch (AgentEventPublisher.EventPublishingRejectedException exception) {
            throw exception;
        } catch (GraphRunnerException | RuntimeException exception) {
            log.error("Conversation agent run failed conversationId={} runId={} exceptionType={}", conversationId,
                    runId, exception.getClass().getName(), exception);
            publishFailure(eventSink, conversationId, jobResearchTaskId, runId, terminalEventPublished, exception);
        }
    }

    private void mapOutput(AgentEventPublisher.Sink eventSink, Long conversationId, Long jobResearchTaskId,
            String runId, NodeOutput output, AtomicBoolean terminalEventPublished) {
        if (output instanceof StreamingOutput<?> streamingOutput) {
            OutputType outputType = streamingOutput.getOutputType();
            if (outputType == OutputType.AGENT_TOOL_FINISHED) {
                publish(eventSink, conversationId,
                        AgentEvent.toolFinished(runId, 0, "research", "已完成一步调研",
                        "正在整理岗位要求。", "job-research", Map.of("mode", MODE), null));
            }
        }
        if (output.isEND()) {
            AssistantMessage result = output.state().value(ConversationAgentFactory.RESULT_KEY,
                            AssistantMessage.class)
                    .orElseThrow(() -> new IllegalStateException("Agent did not return a structured market summary"));
            MarketSummaryData summary = outputConverter.convert(result.getText());
            if (!validator.validate(summary).isEmpty()) {
                throw new IllegalArgumentException("Agent market summary failed validation");
            }
            resultPersister.persist(jobResearchTaskId, summary);
            publish(eventSink, conversationId, AgentEvent.resultCard(runId, 0, "summary", "岗位市场摘要",
                    "已生成结构化岗位调研结果。",
                    MarketSummaryPayload.from(MODE, summary, jobResearchTaskId), null));
            publish(eventSink, conversationId, AgentEvent.done(runId, 0, "complete", "岗位调研完成",
                    "调研结果已显示在当前对话中。", Map.of("mode", MODE, "success", true), null));
            terminalEventPublished.set(true);
        }
    }

    private void publishFailure(AgentEventPublisher.Sink eventSink, Long conversationId, Long taskId, String runId,
            AtomicBoolean terminalEventPublished, Throwable exception) {
        if (!terminalEventPublished.compareAndSet(false, true)) {
            return;
        }
        String reason = failureReason(exception);
        String errorCode = isTimeout(exception) ? "JOB_RESEARCH_TIMEOUT" : "JOB_RESEARCH_FAILED";
        try {
            failurePersister.fail(taskId, reason);
        } catch (RuntimeException persistenceFailure) {
            log.warn("Could not persist failed research task taskId={}", taskId, persistenceFailure);
        }
        publish(eventSink, conversationId, AgentEvent.error(runId, 0, "research", "岗位调研未完成",
                reason, Map.of("mode", MODE, "errorCode", errorCode), null));
        publish(eventSink, conversationId, AgentEvent.done(runId, 0, "complete", "岗位调研已结束",
                "可以使用下方按钮重试。", Map.of("mode", MODE, "success", false), null));
    }

    private String failureReason(Throwable exception) {
        if (isTimeout(exception)) {
            return "岗位调研超时，请重试";
        }
        String message = exception.getMessage();
        if (message != null && (message.contains("structured market summary")
                || message.contains("market summary failed validation")
                || message.contains("Could not parse"))) {
            return "岗位调研结果解析失败，请重试";
        }
        return "岗位调研失败，请重试";
    }

    private boolean isTimeout(Throwable throwable) {
        for (Throwable current = throwable; current != null; current = current.getCause()) {
            if (current instanceof java.util.concurrent.TimeoutException
                    || current.getClass().getName().contains("TimeoutException")
                    || current.getMessage() != null && current.getMessage().toLowerCase().contains("timeout")) {
                return true;
            }
        }
        return false;
    }

    private AgentEvent publish(AgentEventPublisher.Sink eventSink, Long conversationId, AgentEvent event) {
        return eventSink.publish(conversationId, event);
    }

    @FunctionalInterface
    interface NodeStream {
        Flux<NodeOutput> stream(Long jobResearchTaskId, String prompt, RunnableConfig config)
                throws GraphRunnerException;
    }

    @FunctionalInterface
    interface ResultPersister {
        void persist(Long taskId, MarketSummaryData summary);
    }

    @FunctionalInterface
    interface FailurePersister {
        void fail(Long taskId, String reason);
    }
}
