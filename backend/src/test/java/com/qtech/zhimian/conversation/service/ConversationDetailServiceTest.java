package com.qtech.zhimian.conversation.service;

import com.qtech.zhimian.conversation.entity.ConversationMessage;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.web.AgentEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ConversationDetailServiceTest {

    @Test
    void restoresChronologicalMessagesSanitizedActivitiesAndResultCards() {
        ConversationOrchestrator orchestrator = mock(ConversationOrchestrator.class);
        ConversationMessageMapper messageMapper = mock(ConversationMessageMapper.class);
        ConversationEventStore eventStore = mock(ConversationEventStore.class);
        ConversationSession session = session(101L);
        given(orchestrator.requireOwnership(7L, 101L)).willReturn(session);
        given(messageMapper.selectByConversationIdOrdered(101L)).willReturn(List.of(
                message(11L, "run-a", "first-key", "First question", 1L, "2026-07-22T01:00:00Z", 88L),
                message(12L, "run-b", "second-key", "Follow up", 2L, "2026-07-22T01:03:00Z", null),
                storedAssistantMessage()));
        given(eventStore.listConversationEvents(101L)).willReturn(List.of(
                AgentEvent.messageDelta("run-a", 1L, "First ", null, Instant.parse("2026-07-22T01:01:00Z")),
                AgentEvent.toolStarted("run-a", 2L, "research", "Searching", "Private args omitted",
                        "job-search", Map.of("query", "secret"), Instant.parse("2026-07-22T01:01:30Z")),
                AgentEvent.messageDelta("run-a", 3L, "answer", null, Instant.parse("2026-07-22T01:02:00Z")),
                AgentEvent.toolFinished("run-a", 4L, "research", "Search complete", "Two sources",
                        "job-search", Map.of("raw", "secret"), Instant.parse("2026-07-22T01:02:30Z")),
                AgentEvent.messageDelta("run-b", 1L, "Second answer", null,
                        Instant.parse("2026-07-22T01:04:00Z")),
                AgentEvent.resultCard("run-a", 5L, "research", "Market summary", "Structured result",
                        Map.of("requiredSkills", List.of("Java")), Instant.parse("2026-07-22T01:05:00Z"))));

        ConversationDetailService.ConversationDetail detail =
                new ConversationDetailService(orchestrator, messageMapper, eventStore).get(7L, 101L);

        verify(orchestrator).requireOwnership(7L, 101L);
        assertThat(detail.session().sessionId()).isEqualTo(101L);
        assertThat(detail.messages()).extracting(ConversationDetailService.MessageSnapshot::content)
                .containsExactly("First question", "First answer", "Follow up", "Second answer");
        assertThat(detail.messages()).extracting(ConversationDetailService.MessageSnapshot::sequence)
                .containsExactly(1L, 2L, 3L, 4L);
        assertThat(detail.messages().get(0).clientMessageKey()).isEqualTo("first-key");
        assertThat(detail.activities()).hasSize(2);
        assertThat(detail.activities()).extracting(ConversationDetailService.ActivitySnapshot::status)
                .containsExactly("running", "succeeded");
        assertThat(detail.activities().get(0).tool()).isEqualTo("job-search");
        assertThat(detail.resultCards()).singleElement().satisfies(card -> {
            assertThat(card.jobResearchTaskId()).isEqualTo(88L);
            assertThat(card.payload()).isEqualTo(Map.of("requiredSkills", List.of("Java")));
        });
    }

    private ConversationSession session(Long id) {
        ConversationSession session = new ConversationSession();
        session.setId(id);
        session.setUserId(7L);
        session.setStatus("ACTIVE");
        session.setTargetRole("Java backend engineer");
        session.setCity("Shanghai");
        return session;
    }

    private ConversationMessage message(Long id, String runId, String key, String content, Long sequence,
            String timestamp, Long taskId) {
        ConversationMessage message = new ConversationMessage();
        message.setId(id);
        message.setConversationId(101L);
        message.setRole("USER");
        message.setRunId(runId);
        message.setIdempotencyKey(key);
        message.setContent(content);
        message.setMessageSequence(sequence);
        message.setTimestamp(Instant.parse(timestamp));
        message.setJobResearchTaskId(taskId);
        return message;
    }

    private ConversationMessage storedAssistantMessage() {
        ConversationMessage message = message(13L, "legacy-run", null, "Must not be restored twice", 3L,
                "2026-07-22T01:06:00Z", null);
        message.setRole("ASSISTANT");
        return message;
    }
}
