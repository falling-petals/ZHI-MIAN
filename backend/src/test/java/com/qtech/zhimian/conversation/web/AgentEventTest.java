package com.qtech.zhimian.conversation.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentEventTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void serializesToolFinishedEventWithStableContract() throws JsonProcessingException {
        AgentEvent event = AgentEvent.toolFinished(
                "run-1", 8L, "岗位洞察", "已读取公开岗位要求",
                "从 8 个公开岗位中提取出 12 项高频技能", "extractJobRequirements",
                Map.of("skillCount", 12), Instant.parse("2026-07-19T12:00:00Z"));

        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(event));

        assertThat(json.get("runId").asText()).isEqualTo("run-1");
        assertThat(json.get("sequence").asLong()).isEqualTo(8L);
        assertThat(json.get("type").asText()).isEqualTo("TOOL_FINISHED");
        assertThat(json.get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(json.get("tool").asText()).isEqualTo("extractJobRequirements");
        assertThat(json.get("payload").get("skillCount").asInt()).isEqualTo(12);
        assertThat(json.get("timestamp").asText()).isEqualTo("2026-07-19T12:00:00Z");
    }

    @Test
    void exposesExactlyTheSupportedEventTypes() {
        assertThat(AgentEventType.values()).containsExactly(
                AgentEventType.MESSAGE_DELTA,
                AgentEventType.AGENT_STATUS,
                AgentEventType.TOOL_STARTED,
                AgentEventType.TOOL_FINISHED,
                AgentEventType.RESULT_CARD,
                AgentEventType.ERROR,
                AgentEventType.DONE);
        assertThat(AgentEventStatus.values()).containsExactly(
                AgentEventStatus.RUNNING,
                AgentEventStatus.SUCCEEDED,
                AgentEventStatus.FAILED,
                AgentEventStatus.DONE);
    }

    @Test
    void factoriesAssignClosedStatusesConsistently() {
        assertThat(AgentEvent.messageDelta("run-1", 1L, "delta").status())
                .isEqualTo(AgentEventStatus.RUNNING);
        assertThat(AgentEvent.agentStatus("run-1", 2L, "stage", "title", "summary").status())
                .isEqualTo(AgentEventStatus.RUNNING);
        assertThat(AgentEvent.toolStarted("run-1", 3L, "stage", "title", "summary", "tool", null).status())
                .isEqualTo(AgentEventStatus.RUNNING);
        assertThat(AgentEvent.toolFinished("run-1", 4L, "stage", "title", "summary", "tool", null).status())
                .isEqualTo(AgentEventStatus.SUCCEEDED);
        assertThat(AgentEvent.resultCard("run-1", 5L, "stage", "title", "summary", null).status())
                .isEqualTo(AgentEventStatus.SUCCEEDED);
        assertThat(AgentEvent.error("run-1", 6L, "stage", "title", "summary", null).status())
                .isEqualTo(AgentEventStatus.FAILED);
        assertThat(AgentEvent.done("run-1", 7L, "stage", "title", "summary", null).status())
                .isEqualTo(AgentEventStatus.DONE);
    }

    @Test
    void rejectsUnknownEventType() {
        assertThatThrownBy(() -> objectMapper.readValue(
                "{\"runId\":\"run-1\",\"sequence\":1,\"type\":\"NOT_A_REAL_EVENT\"}",
                AgentEvent.class))
                .isInstanceOf(JsonProcessingException.class)
                .hasMessageContaining("NOT_A_REAL_EVENT");
    }
}
