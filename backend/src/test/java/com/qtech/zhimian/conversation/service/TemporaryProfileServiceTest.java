package com.qtech.zhimian.conversation.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.web.SaveTemporaryProfileRequest;
import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import com.qtech.zhimian.resume.service.ResumeService;
import com.qtech.zhimian.resume.web.CreateResumeRequest;
import org.junit.jupiter.api.Test;

class TemporaryProfileServiceTest {

    @Test
    void savesANewResumeVersionAndCanDiscardOnlyTemporaryFacts() {
        ResumeService resumeService = mock(ResumeService.class);
        given(resumeService.saveStructuredVersion(eq(3L), any(CreateResumeRequest.class),
                any(ResumeStructuredData.class)))
                .willReturn(new ResumeService.ResumeResult(12L, "Java 后端求职简历", 2, "raw", "Java 后端",
                        "青岛", null));
        TemporaryProfileService service = new TemporaryProfileService(new ObjectMapper(), resumeService);
        ConversationSession session = new ConversationSession();
        session.setTargetRole("Java 后端");
        session.setCity("青岛");
        session.setTemporaryProfileJson("{\"name\":\"张三\",\"contact\":\"13800138000\",\"skills\":[\"Java\"]}");

        ResumeService.ResumeResult saved = service.save(3L, session,
                new SaveTemporaryProfileRequest("Java 后端求职简历"));
        service.discard(session);

        assertThat(saved.id()).isEqualTo(12L);
        assertThat(session.getTemporaryProfileJson()).isNull();
        assertThat(session.getTargetRole()).isEqualTo("Java 后端");
    }

    @Test
    void rejectsInvalidStructuredResumeBeforePersistence() {
        ResumeService resumeService = mock(ResumeService.class);
        TemporaryProfileService service = new TemporaryProfileService(new ObjectMapper(), resumeService);
        ConversationSession session = new ConversationSession();
        session.setTargetRole("Java 后端");
        session.setTemporaryProfileJson("{\"name\":\"张三\",\"contact\":\"13800138000\","
                + "\"skills\":[\"" + "技".repeat(51) + "\"]}");

        assertThatThrownBy(() -> service.save(3L, session, new SaveTemporaryProfileRequest("求职简历")))
                .isInstanceOfSatisfying(com.qtech.zhimian.common.exception.BusinessException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo("RESUME_DATA_INVALID"));
        verify(resumeService, never()).saveStructuredVersion(any(), any(), any());
    }

    @Test
    void savesNaturalNameAndContactGivenInOneMessage() {
        ResumeService resumeService = mock(ResumeService.class);
        given(resumeService.saveStructuredVersion(eq(3L), any(CreateResumeRequest.class),
                any(ResumeStructuredData.class)))
                .willReturn(new ResumeService.ResumeResult(13L, "Java 后端求职简历", 1, "raw", "Java 后端",
                        "青岛", null));
        TemporaryProfileService service = new TemporaryProfileService(new ObjectMapper(), resumeService);
        ConversationSession session = new ConversationSession();
        session.setTargetRole("Java 后端");

        service.update(session, "我做过经典的苍穹外卖项目");
        service.update(session, "小明，15227368473");
        ResumeService.ResumeResult saved = service.save(3L, session,
                new SaveTemporaryProfileRequest("Java 后端求职简历"));

        assertThat(saved.id()).isEqualTo(13L);
        assertThat(service.readProfile(session).facts())
                .containsEntry("name", "小明")
                .containsEntry("contact", "15227368473");
    }

    @Test
    void ignoresWorkflowPromptsWhenExtractingFacts() {
        TemporaryProfileService service = new TemporaryProfileService(new ObjectMapper());
        ConversationSession session = new ConversationSession();

        service.update(session, "请使用我刚选择的简历，结合当前岗位洞察进行岗位匹配诊断。");
        service.update(session, "请使用我选择的简历，结合刚才的岗位调研开始模拟面试。");

        assertThat(service.readProfile(session).facts()).isEmpty();
        assertThat(session.getTargetRole()).isNull();
        assertThat(session.getCity()).isNull();
    }

    @Test
    void doesNotExtractBareRoleWords() {
        TemporaryProfileService service = new TemporaryProfileService(new ObjectMapper());
        ConversationSession session = new ConversationSession();

        service.update(session, "帮我看看这个岗位怎么样");

        assertThat(session.getTargetRole()).isNull();
    }
}
