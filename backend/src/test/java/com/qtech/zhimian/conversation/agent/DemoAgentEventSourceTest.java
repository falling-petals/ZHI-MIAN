package com.qtech.zhimian.conversation.agent;

import com.qtech.zhimian.ai.MarketSummaryData;
import com.qtech.zhimian.conversation.service.ConversationEventStore;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.conversation.web.AgentEventType;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class DemoAgentEventSourceTest {

    @Test
    void runPublishesDeterministicStructuredDemoFlowInOrder() {
        List<String> operations = new ArrayList<>();
        ConversationEventStore store = sequencedStore(operations);
        AgentEventPublisher publisher = new AgentEventPublisher(store);
        Validator validator = mock(Validator.class);
        given(validator.validate(any(MarketSummaryData.class))).willReturn(Set.of());
        List<Long> delays = new ArrayList<>();
        DemoAgentEventSource source = new DemoAgentEventSource(publisher, validator, delays::add);
        List<AgentEvent> received = new ArrayList<>();

        try (AgentEventPublisher.Subscription ignored = publisher.subscribe(42L, "run-demo", event -> {
            operations.add("notify-" + event.type());
            received.add(event);
        })) {
            source.run(42L, "run-demo", "Java backend roles in Qingdao");
            await().untilAsserted(() -> assertThat(received).hasSize(5));
        }

        assertThat(received).extracting(AgentEvent::type).containsExactly(
                AgentEventType.AGENT_STATUS,
                AgentEventType.TOOL_STARTED,
                AgentEventType.TOOL_FINISHED,
                AgentEventType.RESULT_CARD,
                AgentEventType.DONE);
        assertThat(received).extracting(AgentEvent::runId).containsOnly("run-demo");
        assertThat(received).extracting(AgentEvent::sequence).containsExactly(1L, 2L, 3L, 4L, 5L);
        assertThat(received).allSatisfy(event -> assertThat(event.summary()).isNotBlank());
        for (AgentEventType type : List.of(AgentEventType.AGENT_STATUS, AgentEventType.TOOL_STARTED,
                AgentEventType.TOOL_FINISHED, AgentEventType.RESULT_CARD, AgentEventType.DONE)) {
            assertThat(operations.indexOf("persist-" + type))
                    .isLessThan(operations.indexOf("notify-" + type));
        }
        assertThat(delays).containsExactly(120L, 120L, 120L, 120L);

        MarketSummaryPayload payload = (MarketSummaryPayload) received.get(3).payload();
        assertThat(payload.mode()).isEqualTo("demo");
        assertThat(payload.toMarketSummaryData()).isEqualTo(new MarketSummaryData(
                payload.requiredSkills(), payload.preferredSkills(), payload.marketKeywords(), payload.summary()));
        assertThat(payload.summary()).doesNotContain("#", "```", "live search");
    }

    @Test
    void runSkipsPacingWhenNoLiveSubscriberExists() {
        List<String> operations = new ArrayList<>();
        AgentEventPublisher publisher = new AgentEventPublisher(sequencedStore(operations));
        Validator validator = mock(Validator.class);
        given(validator.validate(any(MarketSummaryData.class))).willReturn(Set.of());
        List<Long> delays = new ArrayList<>();
        DemoAgentEventSource source = new DemoAgentEventSource(publisher, validator, delays::add);

        source.run(42L, "run-background", "Java backend roles in Qingdao");

        assertThat(delays).isEmpty();
        assertThat(operations).containsExactly(
                "persist-AGENT_STATUS",
                "persist-TOOL_STARTED",
                "persist-TOOL_FINISHED",
                "persist-RESULT_CARD",
                "persist-DONE");
    }

    @Test
    void closedSubscriptionIsNotRetainedOrNotified() {
        ConversationEventStore store = sequencedStore(new ArrayList<>());
        AgentEventPublisher publisher = new AgentEventPublisher(store);
        List<AgentEvent> received = new ArrayList<>();
        AgentEventPublisher.Subscription subscription = publisher.subscribe(42L, "run-demo", received::add);
        subscription.close();

        publisher.publish(42L, AgentEvent.agentStatus("run-demo", 0, "start", "Starting", "Started"));

        assertThat(received).isEmpty();
        assertThat(publisher.hasSubscribers(42L, "run-demo")).isFalse();
    }

    private ConversationEventStore sequencedStore(List<String> operations) {
        ConversationEventStore store = mock(ConversationEventStore.class);
        AtomicLong sequence = new AtomicLong();
        given(store.append(eq(42L), any(AgentEvent.class))).willAnswer(invocation -> {
            AgentEvent event = invocation.getArgument(1);
            operations.add("persist-" + event.type());
            return new AgentEvent(event.runId(), sequence.incrementAndGet(), event.type(), event.stage(), event.title(),
                    event.summary(), event.tool(), event.status(), event.payload(), event.timestamp());
        });
        return store;
    }
}
