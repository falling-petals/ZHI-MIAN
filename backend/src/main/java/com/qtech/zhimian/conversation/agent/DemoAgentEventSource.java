package com.qtech.zhimian.conversation.agent;

import com.qtech.zhimian.ai.MarketSummaryData;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.job.service.JobResearchService;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class DemoAgentEventSource {
    private static final String MODE = "demo";
    private static final long LIVE_STEP_DELAY_MILLIS = 120L;
    private static final MarketSummaryData SAMPLE = new MarketSummaryData(
            List.of("Java", "Spring Boot", "MySQL"),
            List.of("Redis", "Docker"),
            List.of("REST", "缓存", "容器化"),
            "固定演示样本重点覆盖后端基础、数据库能力与项目实战。");

    private final AgentEventPublisher publisher;
    private final Validator validator;
    private final Sleeper sleeper;
    private final ResultPersister resultPersister;

    public DemoAgentEventSource(AgentEventPublisher publisher, Validator validator) {
        this(publisher, validator, DemoAgentEventSource::sleep, (taskId, summary) -> { });
    }

    @Autowired
    public DemoAgentEventSource(AgentEventPublisher publisher, Validator validator,
            JobResearchService jobResearchService) {
        this(publisher, validator, DemoAgentEventSource::sleep, jobResearchService::completeAgentResult);
    }

    DemoAgentEventSource(AgentEventPublisher publisher, Validator validator, Sleeper sleeper) {
        this(publisher, validator, sleeper, (taskId, summary) -> { });
    }

    DemoAgentEventSource(AgentEventPublisher publisher, Validator validator, Sleeper sleeper,
            ResultPersister resultPersister) {
        this.publisher = publisher;
        this.validator = validator;
        this.sleeper = sleeper;
        this.resultPersister = resultPersister;
    }

    public void run(Long conversationId, String runId, String prompt) {
        run(conversationId, runId, prompt, publisher::publish);
    }

    public void run(Long conversationId, String runId, String prompt, AgentEventPublisher.Sink eventSink) {
        publishFlow(conversationId, runId, eventSink);
    }

    public void run(Long conversationId, Long jobResearchTaskId, String runId, String prompt,
            AgentEventPublisher.Sink eventSink) {
        publishFlow(conversationId, jobResearchTaskId, runId, eventSink);
    }

    private void publishFlow(Long conversationId, String runId, AgentEventPublisher.Sink eventSink) {
        publishFlow(conversationId, null, runId, eventSink);
    }

    private void publishFlow(Long conversationId, Long jobResearchTaskId, String runId,
            AgentEventPublisher.Sink eventSink) {
        validateSample();
        Map<String, String> mode = Map.of("mode", MODE);
        eventSink.publish(conversationId, AgentEvent.agentStatus(runId, 0, "research", "正在准备演示样本",
                "使用内置离线岗位样本，不调用外部服务。", mode, null));
        paceWhenObserved(conversationId, runId);
        eventSink.publish(conversationId, AgentEvent.toolStarted(runId, 0, "research", "正在读取演示岗位",
                "读取演示模式内置的公开岗位样本。", "demo-job-sample", mode, null));
        paceWhenObserved(conversationId, runId);
        eventSink.publish(conversationId, AgentEvent.toolFinished(runId, 0, "research", "演示岗位读取完成",
                "已完成固定岗位样本的读取与整理。", "demo-job-sample", mode, null));
        paceWhenObserved(conversationId, runId);
        if (jobResearchTaskId != null) {
            resultPersister.persist(jobResearchTaskId, SAMPLE);
        }
        eventSink.publish(conversationId, AgentEvent.resultCard(runId, 0, "summary", "岗位市场摘要",
                "已根据演示样本生成结构化岗位摘要。",
                MarketSummaryPayload.from(MODE, SAMPLE, jobResearchTaskId), null));
        paceWhenObserved(conversationId, runId);
        eventSink.publish(conversationId, AgentEvent.done(runId, 0, "complete", "演示分析完成",
                "离线演示分析已完成。", mode, null));
    }

    private void paceWhenObserved(Long conversationId, String runId) {
        if (publisher.hasSubscribers(conversationId, runId)) {
            sleeper.sleep(LIVE_STEP_DELAY_MILLIS);
        }
    }

    private void validateSample() {
        if (!validator.validate(SAMPLE).isEmpty()) {
            throw new IllegalStateException("Built-in demo market summary is invalid");
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Demo event pacing was interrupted", exception);
        }
    }

    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis);
    }

    @FunctionalInterface
    interface ResultPersister {
        void persist(Long taskId, MarketSummaryData summary);
    }
}
