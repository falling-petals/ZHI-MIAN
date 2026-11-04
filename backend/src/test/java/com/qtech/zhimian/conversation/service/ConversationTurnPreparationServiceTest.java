package com.qtech.zhimian.conversation.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.qtech.zhimian.conversation.agent.ConversationTurnDecision;
import com.qtech.zhimian.conversation.agent.ConversationTurnIntent;
import com.qtech.zhimian.conversation.agent.ConversationMaterialIntent;
import com.qtech.zhimian.conversation.entity.ConversationMessage;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import com.qtech.zhimian.job.mapper.JobResearchTaskMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ConversationTurnPreparationServiceTest {

    @Test
    void requestsResumeSelectionForStructuredDiagnosisIntent() {
        ConversationSessionMapper sessionMapper = mock(ConversationSessionMapper.class);
        ConversationMessageMapper messageMapper = mock(ConversationMessageMapper.class);
        JobResearchTaskMapper jobTaskMapper = mock(JobResearchTaskMapper.class);
        TemporaryProfileService temporaryProfileService = new TemporaryProfileService(new ObjectMapper());
        ConversationTurnPreparationService service = new ConversationTurnPreparationService(
                sessionMapper, messageMapper, jobTaskMapper, temporaryProfileService);
        ConversationSession session = new ConversationSession();
        ConversationMessage message = new ConversationMessage();
        message.setContent("结合目标岗位帮我检查简历");
        ConversationTurnDecision decision = new ConversationTurnDecision(ConversationTurnIntent.CAREER_CHAT,
                "先选择要诊断的简历。", "Java 后端工程师", "青岛", false, List.of(), false, false,
                ConversationMaterialIntent.RESUME_OPTIMIZATION);

        given(sessionMapper.selectById(3L)).willReturn(session);
        given(messageMapper.selectByConversationIdAndRunId(3L, "run-1")).willReturn(message);

        ConversationTurnPreparationService.PreparedTurn prepared = service.prepare(3L, "run-1", decision);

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) prepared.profileReadiness().payload();
        assertThat(payload).containsEntry("resumeSelectionRequired", true);
        assertThat(payload).containsEntry("materialIntent", "RESUME_OPTIMIZATION");
        assertThat(prepared.jobResearchTaskId()).isNull();
    }

    @Test
    void offersSaveActionWhenConversationAlreadyHasAResumeAndNewFacts() {
        ConversationSessionMapper sessionMapper = mock(ConversationSessionMapper.class);
        ConversationMessageMapper messageMapper = mock(ConversationMessageMapper.class);
        JobResearchTaskMapper jobTaskMapper = mock(JobResearchTaskMapper.class);
        TemporaryProfileService temporaryProfileService = new TemporaryProfileService(new ObjectMapper());
        ConversationTurnPreparationService service = new ConversationTurnPreparationService(
                sessionMapper, messageMapper, jobTaskMapper, temporaryProfileService);
        ConversationSession session = new ConversationSession();
        session.setResumeId(9L);
        session.setTargetRole("Java 后端工程师");
        session.setTemporaryProfileJson("{\"name\":\"张三\",\"contact\":\"13800138000\",\"skills\":[\"Java\"]}");
        ConversationMessage message = new ConversationMessage();
        message.setContent("开始模拟面试");
        ConversationTurnDecision decision = new ConversationTurnDecision(ConversationTurnIntent.CAREER_CHAT,
                "资料齐全", "Java 后端工程师", null, false, List.of(), true, true);

        given(sessionMapper.selectById(3L)).willReturn(session);
        given(messageMapper.selectByConversationIdAndRunId(3L, "run-1")).willReturn(message);

        ConversationTurnPreparationService.PreparedTurn prepared = service.prepare(3L, "run-1", decision);

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) prepared.profileReadiness().payload();
        assertThat(payload).containsEntry("offerSaveResume", false);
        assertThat(payload).containsEntry("offerStartInterview", true);
        assertThat(payload).containsEntry("collectingProfile", false);
        assertThat(payload).containsEntry("missingProfileFields", List.of());
    }

    @Test
    void usesPersistedProfileFactsWhenAgentIncorrectlyOffersSave() {
        ConversationSessionMapper sessionMapper = mock(ConversationSessionMapper.class);
        ConversationMessageMapper messageMapper = mock(ConversationMessageMapper.class);
        JobResearchTaskMapper jobTaskMapper = mock(JobResearchTaskMapper.class);
        TemporaryProfileService temporaryProfileService = new TemporaryProfileService(new ObjectMapper());
        ConversationTurnPreparationService service = new ConversationTurnPreparationService(
                sessionMapper, messageMapper, jobTaskMapper, temporaryProfileService);
        ConversationSession session = new ConversationSession();
        session.setTargetRole("Java 后端工程师");
        session.setTemporaryProfileJson("{\"skills\":[\"Java\"]}");
        ConversationMessage message = new ConversationMessage();
        message.setContent("开始模拟面试");
        ConversationTurnDecision decision = new ConversationTurnDecision(ConversationTurnIntent.CAREER_CHAT,
                "资料齐全", "Java 后端工程师", null, false, List.of(), true, true);

        given(sessionMapper.selectById(3L)).willReturn(session);
        given(messageMapper.selectByConversationIdAndRunId(3L, "run-1")).willReturn(message);

        ConversationTurnPreparationService.PreparedTurn prepared = service.prepare(3L, "run-1", decision);

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) prepared.profileReadiness().payload();
        assertThat(payload).containsEntry("missingProfileFields", List.of("姓名", "手机号或邮箱"));
        assertThat(payload).containsEntry("offerSaveResume", true);
        assertThat(payload).containsEntry("offerStartInterview", false);
    }

    @Test
    void offersSaveActionsWhenUserAsksToSaveWithBoundResumeEvenWithoutNewFacts() {
        ConversationSessionMapper sessionMapper = mock(ConversationSessionMapper.class);
        ConversationMessageMapper messageMapper = mock(ConversationMessageMapper.class);
        JobResearchTaskMapper jobTaskMapper = mock(JobResearchTaskMapper.class);
        TemporaryProfileService temporaryProfileService = new TemporaryProfileService(new ObjectMapper());
        ConversationTurnPreparationService service = new ConversationTurnPreparationService(
                sessionMapper, messageMapper, jobTaskMapper, temporaryProfileService);
        ConversationSession session = new ConversationSession();
        session.setResumeId(9L);
        ConversationMessage message = new ConversationMessage();
        message.setContent("保存简历");
        ConversationTurnDecision decision = new ConversationTurnDecision(ConversationTurnIntent.CAREER_CHAT,
                "好的", null, null, false, List.of(), false, false);

        given(sessionMapper.selectById(3L)).willReturn(session);
        given(messageMapper.selectByConversationIdAndRunId(3L, "run-1")).willReturn(message);

        ConversationTurnPreparationService.PreparedTurn prepared = service.prepare(3L, "run-1", decision);

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) prepared.profileReadiness().payload();
        assertThat(payload).containsEntry("offerSaveResume", true);
        assertThat(payload).containsEntry("existingResumeId", 9L);
        assertThat(prepared.replyOverride()).contains("覆盖当前简历");
    }

    @Test
    void keepsAgentMissingFieldsWhenConversationAlreadyHasAResume() {
        ConversationSessionMapper sessionMapper = mock(ConversationSessionMapper.class);
        ConversationMessageMapper messageMapper = mock(ConversationMessageMapper.class);
        JobResearchTaskMapper jobTaskMapper = mock(JobResearchTaskMapper.class);
        TemporaryProfileService temporaryProfileService = new TemporaryProfileService(new ObjectMapper());
        ConversationTurnPreparationService service = new ConversationTurnPreparationService(
                sessionMapper, messageMapper, jobTaskMapper, temporaryProfileService);
        ConversationSession session = new ConversationSession();
        session.setResumeId(9L);
        ConversationMessage message = new ConversationMessage();
        message.setContent("项目使用了 Go");
        ConversationTurnDecision decision = new ConversationTurnDecision(ConversationTurnIntent.CAREER_CHAT,
                "还需要项目成果。", "Go 后端工程师", null, true, List.of("项目具体成果"),
                true, true, ConversationMaterialIntent.INTERVIEW);

        given(sessionMapper.selectById(3L)).willReturn(session);
        given(messageMapper.selectByConversationIdAndRunId(3L, "run-1")).willReturn(message);

        ConversationTurnPreparationService.PreparedTurn prepared = service.prepare(3L, "run-1", decision);

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) prepared.profileReadiness().payload();
        assertThat(payload).containsEntry("collectingProfile", true);
        assertThat(payload).containsEntry("missingProfileFields", List.of("项目具体成果"));
        assertThat(payload).containsEntry("offerStartInterview", false);
    }
}
