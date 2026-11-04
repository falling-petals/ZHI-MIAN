package com.qtech.zhimian.conversation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.conversation.agent.AgentEventPublisher;
import com.qtech.zhimian.conversation.entity.ConversationMessage;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.AgentRunEventMapper;
import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.inOrder;

class ConversationCommandServiceTest {

    @Test
    void cancelInvalidatesTheDispatchLeaseAndClosesTheRun() {
        Fixture fixture = new Fixture();
        given(fixture.sessionMapper.lockById(7L)).willReturn(7L);
        given(fixture.sessionMapper.selectById(7L)).willReturn(session(7L, 3L));
        given(fixture.messageMapper.cancelDispatch(7L, "run-old")).willReturn(1);

        fixture.service.cancel(3L, 7L, "run-old");

        verify(fixture.messageMapper).cancelDispatch(7L, "run-old");
        verify(fixture.sessionMapper).markActiveIfCurrent(7L, "run-old");
        verify(fixture.publisher).publish(org.mockito.ArgumentMatchers.eq(7L),
                org.mockito.ArgumentMatchers.argThat(event -> event.runId().equals("run-old")
                        && event.type().name().equals("DONE")));
    }

    @Test
    void editReplacesOnlyTheLatestUserMessageAndDispatchesANewRun() {
        Fixture fixture = new Fixture();
        ConversationMessage latest = new ConversationMessage();
        latest.setId(41L);
        latest.setConversationId(7L);
        latest.setRole("USER");
        latest.setRunId("run-old");
        given(fixture.sessionMapper.lockById(7L)).willReturn(7L);
        given(fixture.sessionMapper.selectById(7L)).willReturn(session(7L, 3L));
        given(fixture.messageMapper.selectLatestUserMessageForUpdate(7L)).willReturn(latest);
        given(fixture.messageMapper.replaceForEdit(org.mockito.ArgumentMatchers.eq(7L),
                org.mockito.ArgumentMatchers.eq(41L), org.mockito.ArgumentMatchers.eq("修改后的问题"),
                anyString(), org.mockito.ArgumentMatchers.eq("edit-key"))).willReturn(1);

        ConversationOrchestrator.RunResult result = fixture.service.editLatest(
                3L, 7L, 41L, "修改后的问题", "edit-key");

        assertThat(result.runId()).startsWith("run-");
        assertThat(result.messageId()).isEqualTo(41L);
        verify(fixture.messageMapper).cancelForReplacement(7L, "run-old");
        verify(fixture.eventMapper).deleteByConversationIdAndRunId(7L, "run-old");
        verify(fixture.sessionMapper).startRun(7L, result.runId());
        verify(fixture.dispatcher).dispatch(7L, null, result.runId(), "修改后的问题");

        assertThatThrownBy(() -> fixture.service.editLatest(3L, 7L, 40L, "不能编辑", "edit-other"))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo("MESSAGE_NOT_EDITABLE"));
        verify(fixture.eventMapper, never()).deleteByConversationIdAndRunId(7L, "run-other");
    }

    @Test
    void editRebuildsTemporaryProfileFromCurrentUserMessagesBeforeStartingTheRun() throws Exception {
        Fixture fixture = new Fixture();
        ConversationSession session = session(7L, 3L);
        session.setResumeId(19L);
        session.setTargetRole("Python backend");
        session.setCity("Beijing");
        session.setTemporaryProfileJson("{\"role\":\"Python backend\",\"city\":\"Beijing\","
                + "\"skills\":[\"Python\"],\"jobDescription\":\"Java position\","
                + "\"jobDescriptionName\":\"job.txt\"}");
        ConversationMessage latest = userMessage(41L, "run-old", "old message");
        ConversationMessage first = userMessage(40L, "run-first",
                "My email is liming@example.com and I use Java");
        ConversationMessage edited = userMessage(41L, "run-new", "Tell me about interviews");
        given(fixture.sessionMapper.lockById(7L)).willReturn(7L);
        given(fixture.sessionMapper.selectById(7L)).willReturn(session);
        given(fixture.messageMapper.selectLatestUserMessageForUpdate(7L)).willReturn(latest);
        given(fixture.messageMapper.replaceForEdit(org.mockito.ArgumentMatchers.eq(7L),
                org.mockito.ArgumentMatchers.eq(41L), org.mockito.ArgumentMatchers.eq(edited.getContent()),
                anyString(), org.mockito.ArgumentMatchers.eq("edit-key"))).willReturn(1);
        given(fixture.messageMapper.selectByConversationIdOrdered(7L)).willReturn(List.of(first, edited));

        fixture.service.editLatest(3L, 7L, 41L, edited.getContent(), "edit-key");

        assertThat(session.getResumeId()).isEqualTo(19L);
        assertThat(session.getTargetRole()).isNull();
        assertThat(session.getCity()).isNull();
        var facts = new ObjectMapper().readTree(session.getTemporaryProfileJson());
        assertThat(facts.path("skills").toString()).contains("Java").doesNotContain("Python");
        assertThat(facts.path("contact").asText()).isEqualTo("liming@example.com");
        assertThat(facts.path("jobDescription").asText()).isEqualTo("Java position");
        assertThat(facts.path("jobDescriptionName").asText()).isEqualTo("job.txt");
        var ordered = inOrder(fixture.sessionMapper);
        ordered.verify(fixture.sessionMapper).updateTemporaryProfile(7L, null, null,
                session.getTemporaryProfileJson());
        ordered.verify(fixture.sessionMapper).startRun(org.mockito.ArgumentMatchers.eq(7L), anyString());
    }

    private static ConversationMessage userMessage(Long id, String runId, String content) {
        ConversationMessage message = new ConversationMessage();
        message.setId(id);
        message.setConversationId(7L);
        message.setRole("USER");
        message.setRunId(runId);
        message.setContent(content);
        return message;
    }

    private static ConversationSession session(Long id, Long userId) {
        ConversationSession session = new ConversationSession();
        session.setId(id);
        session.setUserId(userId);
        return session;
    }

    private static final class Fixture {
        private final ConversationSessionMapper sessionMapper = mock(ConversationSessionMapper.class);
        private final ConversationMessageMapper messageMapper = mock(ConversationMessageMapper.class);
        private final AgentRunEventMapper eventMapper = mock(AgentRunEventMapper.class);
        private final ConversationRunDispatcher dispatcher = mock(ConversationRunDispatcher.class);
        private final AgentEventPublisher publisher = mock(AgentEventPublisher.class);
        private final TemporaryProfileService temporaryProfileService = new TemporaryProfileService(new ObjectMapper());
        private final ConversationCommandService service = new ConversationCommandService(
                sessionMapper, messageMapper, eventMapper, dispatcher, publisher, temporaryProfileService);
    }
}
