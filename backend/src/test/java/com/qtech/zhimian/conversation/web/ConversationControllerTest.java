package com.qtech.zhimian.conversation.web;

import com.qtech.zhimian.auth.security.CurrentUser;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.conversation.agent.AgentEventPublisher;
import com.qtech.zhimian.conversation.service.ConversationEventStore;
import com.qtech.zhimian.conversation.service.ConversationDetailService;
import com.qtech.zhimian.conversation.service.ConversationOrchestrator;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ConversationControllerTest {

    @Test
    void listReturnsStableServerConversationSummariesForAuthenticatedUser() {
        ConversationOrchestrator orchestrator = mock(ConversationOrchestrator.class);
        var summary = new ConversationOrchestrator.ConversationSummary(
                101L, "我该怎么准备第一次技术面试？", "ACTIVE", LocalDateTime.of(2026, 7, 23, 10, 0));
        var page = new ConversationOrchestrator.ConversationPage(List.of(summary), "next-page", true);
        given(orchestrator.list(7L, 20, null)).willReturn(page);
        ConversationController controller = new ConversationController(orchestrator, mock(ConversationEventStore.class),
                mock(AgentEventPublisher.class), mock(ConversationDetailService.class));

        var response = controller.list(new CurrentUser(7L, "alice"), 20, null);

        assertThat(response.data()).isEqualTo(page);
        verify(orchestrator).list(7L, 20, null);
    }

    @Test
    void createUsesAuthenticatedUserForResumeOwnershipValidation() {
        ConversationOrchestrator orchestrator = mock(ConversationOrchestrator.class);
        given(orchestrator.create(eq(7L), any())).willReturn(
                new ConversationOrchestrator.ConversationResult(101L, "ACTIVE", null, null, 44L, "run-1", 88L));
        ConversationController controller = new ConversationController(orchestrator, mock(ConversationEventStore.class),
                mock(AgentEventPublisher.class), mock(ConversationDetailService.class));

        controller.create(new CurrentUser(7L, "alice"),
                new CreateConversationRequest("开始对话", 44L, "岗位职责：开发服务", "Java JD.pdf", null));

        verify(orchestrator).create(eq(7L), org.mockito.ArgumentMatchers.argThat(command ->
                command.resumeId().equals(44L)
                        && command.jobDescription().equals("岗位职责：开发服务")
                        && command.jobDescriptionName().equals("Java JD.pdf")));
    }

    @Test
    void createReturnsRunMetadataFromOrchestrator() {
        ConversationOrchestrator orchestrator = mock(ConversationOrchestrator.class);
        given(orchestrator.create(eq(7L), any())).willReturn(
                new ConversationOrchestrator.ConversationResult(101L, "RUNNING", "Java", "Shanghai", null,
                        "run-1", 88L));
        ConversationController controller = new ConversationController(orchestrator, mock(ConversationEventStore.class),
                mock(AgentEventPublisher.class), mock(ConversationDetailService.class));

        var response = controller.create(new CurrentUser(7L, "alice"),
                new CreateConversationRequest("Start conversation", null, null, null, "create-key"));

        assertThat(response.data().runId()).isEqualTo("run-1");
        assertThat(response.data().jobResearchTaskId()).isEqualTo(88L);
    }

    @Test
    void sendMessagePassesOptionalMaterialsToTheConversation() {
        ConversationOrchestrator orchestrator = mock(ConversationOrchestrator.class);
        given(orchestrator.sendMessage(eq(7L), eq(101L), any())).willReturn(
                new ConversationOrchestrator.RunResult("run-2", null, 55L));
        ConversationController controller = new ConversationController(orchestrator, mock(ConversationEventStore.class),
                mock(AgentEventPublisher.class), mock(ConversationDetailService.class));

        controller.sendMessage(new CurrentUser(7L, "alice"), 101L,
                new SendConversationMessageRequest("继续", 44L, "岗位要求：熟悉 Spring", "岗位说明.pdf", null));

        verify(orchestrator).sendMessage(eq(7L), eq(101L),
                org.mockito.ArgumentMatchers.argThat(command -> command.resumeId().equals(44L)
                        && command.jobDescription().equals("岗位要求：熟悉 Spring")
                        && command.jobDescriptionName().equals("岗位说明.pdf")));
    }

    @Test
    void detailUsesAuthenticatedUserAndConversationId() {
        ConversationOrchestrator orchestrator = mock(ConversationOrchestrator.class);
        ConversationDetailService detailService = mock(ConversationDetailService.class);
        ConversationDetailService.ConversationDetail detail = new ConversationDetailService.ConversationDetail(
                new ConversationDetailService.SessionSnapshot(101L, "ACTIVE", null, null, null),
                List.of(), List.of(), List.of());
        given(detailService.get(7L, 101L)).willReturn(detail);
        ConversationController controller = new ConversationController(orchestrator, mock(ConversationEventStore.class),
                mock(AgentEventPublisher.class), detailService);

        var response = controller.get(new CurrentUser(7L, "alice"), 101L);

        assertThat(response.data()).isSameAs(detail);
        verify(detailService).get(7L, 101L);
    }

    @Test
    void streamReplaysEventsAfterLastEventIdAndSubscribesBeforeReturningEmitter() {
        ConversationOrchestrator orchestrator = mock(ConversationOrchestrator.class);
        ConversationEventStore store = mock(ConversationEventStore.class);
        AgentEventPublisher publisher = mock(AgentEventPublisher.class);
        given(store.replay(101L, "run-1", 3L)).willReturn(List.of(
                AgentEvent.messageDelta("run-1", 4L, "replayed", null, Instant.now())));
        given(publisher.subscribe(eq(101L), eq("run-1"), any())).willReturn(() -> { });
        ConversationController controller = new ConversationController(orchestrator, store, publisher,
                mock(ConversationDetailService.class));

        SseEmitter emitter = controller.stream(new CurrentUser(7L, "alice"), 101L, "run-1", "3");

        assertThat(emitter).isNotNull();
        verify(orchestrator).requireOwnership(7L, 101L);
        verify(store).replay(101L, "run-1", 3L);
        verify(publisher).subscribe(eq(101L), eq("run-1"), any());
    }

    @Test
    void streamRejectsMalformedLastEventIdWithStableValidationError() {
        ConversationController controller = new ConversationController(mock(ConversationOrchestrator.class),
                mock(ConversationEventStore.class), mock(AgentEventPublisher.class),
                mock(ConversationDetailService.class));

        assertThatThrownBy(() -> controller.stream(new CurrentUser(7L, "alice"), 101L, "run-1", "nope"))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo("VALIDATION_ERROR"));
    }
}
