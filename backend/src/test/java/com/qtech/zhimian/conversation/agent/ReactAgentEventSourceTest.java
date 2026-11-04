package com.qtech.zhimian.conversation.agent;

import com.alibaba.cloud.ai.graph.NodeOutput;
import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.GraphRepresentation;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.streaming.OutputType;
import com.alibaba.cloud.ai.graph.streaming.StreamingOutput;
import com.qtech.zhimian.ai.MarketSummaryData;
import com.qtech.zhimian.ai.StructuredAiClient;
import com.qtech.zhimian.conversation.service.ConversationEventStore;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.conversation.web.AgentEventType;
import com.qtech.zhimian.job.mapper.JobResearchLogMapper;
import com.qtech.zhimian.job.search.JobSearchProperties;
import com.qtech.zhimian.job.search.JobSearchProvider;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class ReactAgentEventSourceTest {

    @Test
    void factoryRegistersConversationAuditHook() {
        @SuppressWarnings("unchecked")
        ObjectProvider<ChatModel> models = mock(ObjectProvider.class);
        given(models.getIfAvailable()).willReturn(mock(ChatModel.class));
        ConversationAgentFactory factory = new ConversationAgentFactory(
                models,
                mock(JobSearchProvider.class),
                mock(StructuredAiClient.class),
                mock(JobResearchLogMapper.class),
                new JobSearchProperties("fixed", null, List.of("example.com")));

        ReactAgent agent = factory.create(9L);

        String graph = agent.getStateGraph().getGraph(GraphRepresentation.Type.MERMAID).content();
        assertThat(graph).contains("conversation-audit");
    }

    @Test
    @SuppressWarnings("unchecked")
    void runMapsModelToolAndFinalNodeWithoutLeakingInternalDetails() {
        MarketSummaryData summary = new MarketSummaryData(
                List.of("Java", "Spring Boot"), List.of("Docker"), List.of("REST"), "Backend market summary");
        StreamingOutput<Object> modelChunk = mock(StreamingOutput.class);
        given(modelChunk.getOutputType()).willReturn(OutputType.AGENT_MODEL_STREAMING);
        given(modelChunk.chunk()).willReturn("Found relevant backend roles.");
        given(modelChunk.node()).willReturn("_AGENT_MODEL_");
        StreamingOutput<Object> toolFinished = mock(StreamingOutput.class);
        given(toolFinished.getOutputType()).willReturn(OutputType.AGENT_TOOL_FINISHED);
        given(toolFinished.node()).willReturn("_AGENT_TOOL_");
        NodeOutput finalNode = mock(NodeOutput.class);
        given(finalNode.isEND()).willReturn(true);
        given(finalNode.state()).willReturn(new OverAllState(Map.of("marketSummary", new AssistantMessage("""
                {"requiredSkills":["Java","Spring Boot"],"preferredSkills":["Docker"],
                 "marketKeywords":["REST"],"summary":"Backend market summary"}
                """))));

        List<AgentEvent> received = new ArrayList<>();
        AgentEventPublisher publisher = publisher();
        Validator validator = mock(Validator.class);
        given(validator.validate(any(MarketSummaryData.class))).willReturn(Set.of());
        AtomicReference<RunnableConfig> config = new AtomicReference<>();
        ReactAgentEventSource source = new ReactAgentEventSource((taskId, prompt, runnableConfig) -> {
            assertThat(taskId).isEqualTo(9L);
            assertThat(prompt).isEqualTo("Research Java roles");
            config.set(runnableConfig);
            return Flux.just(modelChunk, toolFinished, finalNode);
        }, publisher, validator);

        try (AgentEventPublisher.Subscription ignored = publisher.subscribe(42L, "run-live", received::add)) {
            source.run(42L, 9L, "run-live", "Research Java roles");
            await().untilAsserted(() -> assertThat(received).hasSize(4));
        }

        assertThat(config.get().threadId()).contains("run-live");
        assertThat(received).extracting(AgentEvent::type).containsExactly(
                AgentEventType.AGENT_STATUS,
                AgentEventType.TOOL_FINISHED,
                AgentEventType.RESULT_CARD,
                AgentEventType.DONE);
        assertThat(received.get(1).payload()).isEqualTo(Map.of("mode", "live"));
        assertThat(received.get(1).tool()).isEqualTo("job-research");
        MarketSummaryPayload result = (MarketSummaryPayload) received.get(2).payload();
        assertThat(result.mode()).isEqualTo("live");
        assertThat(result.toMarketSummaryData()).isEqualTo(summary);
    }

    @Test
    @SuppressWarnings("unchecked")
    void terminalValidationFailurePublishesErrorBeforeDone() {
        MarketSummaryData invalid = new MarketSummaryData(List.of(), List.of(), List.of(), "invalid");
        NodeOutput finalNode = mock(NodeOutput.class);
        given(finalNode.isEND()).willReturn(true);
        given(finalNode.state()).willReturn(new OverAllState(Map.of("marketSummary", new AssistantMessage("""
                {"requiredSkills":[],"preferredSkills":[],"marketKeywords":[],"summary":"invalid"}
                """))));
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        List<AgentEvent> received = new ArrayList<>();
        AgentEventPublisher publisher = publisher();
        ReactAgentEventSource source = new ReactAgentEventSource(
                (taskId, prompt, config) -> Flux.just(finalNode), publisher, validator);

        try (AgentEventPublisher.Subscription ignored = publisher.subscribe(42L, "run-error", received::add)) {
            source.run(42L, 9L, "run-error", "Research Java roles");
            await().untilAsserted(() -> assertThat(received).hasSize(3));
        }

        assertThat(received).extracting(AgentEvent::type).containsExactly(
                AgentEventType.AGENT_STATUS, AgentEventType.ERROR, AgentEventType.DONE);
        assertThat(received.get(1).summary()).doesNotContain("ConstraintViolation", "marketSummary", "invalid");
        assertThat(received.get(2).status().name()).isEqualTo("DONE");
    }

    @Test
    void streamTimeoutPublishesErrorBeforeDone() {
        List<AgentEvent> received = new ArrayList<>();
        AgentEventPublisher publisher = publisher();
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        ReactAgentEventSource source = new ReactAgentEventSource(
                (taskId, prompt, config) -> Flux.never(), publisher, validator, Duration.ofMillis(20));

        try (AgentEventPublisher.Subscription ignored = publisher.subscribe(42L, "run-timeout", received::add)) {
            source.run(42L, 9L, "run-timeout", "Research Java roles");
            await().untilAsserted(() -> assertThat(received).hasSize(3));
        }

        assertThat(received).extracting(AgentEvent::type).containsExactly(
                AgentEventType.AGENT_STATUS, AgentEventType.ERROR, AgentEventType.DONE);
    }

    private AgentEventPublisher publisher() {
        ConversationEventStore store = mock(ConversationEventStore.class);
        AtomicLong sequence = new AtomicLong();
        given(store.append(eq(42L), any(AgentEvent.class))).willAnswer(invocation -> {
            AgentEvent event = invocation.getArgument(1);
            return new AgentEvent(event.runId(), sequence.incrementAndGet(), event.type(), event.stage(), event.title(),
                    event.summary(), event.tool(), event.status(), event.payload(), event.timestamp());
        });
        return new AgentEventPublisher(store);
    }
}
