package com.qtech.zhimian.conversation.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;

import com.qtech.zhimian.conversation.entity.ConversationMessage;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import com.qtech.zhimian.resume.entity.Resume;
import com.qtech.zhimian.resume.mapper.ResumeMapper;
import com.qtech.zhimian.job.entity.JobMarketSummary;
import com.qtech.zhimian.job.entity.JobResearchTask;
import com.qtech.zhimian.job.mapper.JobMarketSummaryMapper;
import com.qtech.zhimian.job.mapper.JobResearchTaskMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class ConversationContextServiceTest {

    @Test
    void includesSelectedResumeRoleAndStructuredDataInPrompt() {
        ConversationSessionMapper sessionMapper = mock(ConversationSessionMapper.class);
        ConversationMessageMapper messageMapper = mock(ConversationMessageMapper.class);
        ConversationEventStore eventStore = mock(ConversationEventStore.class);
        ResumeMapper resumeMapper = mock(ResumeMapper.class);
        ConversationContextService service = new ConversationContextService(
                sessionMapper, messageMapper, eventStore, resumeMapper, null);

        ConversationSession session = new ConversationSession();
        session.setUserId(7L);
        session.setResumeId(12L);
        ConversationMessage current = new ConversationMessage();
        current.setRunId("run-1");
        current.setContent("开始模拟面试");
        Resume resume = new Resume();
        resume.setTitle("前端求职简历");
        resume.setRawText("姓名：李四");
        resume.setTargetRole("前端工程师");
        resume.setStructuredData("{\"skills\":[\"Vue\"],\"projects\":[{\"name\":\"校园平台\"}]}");

        given(sessionMapper.selectById(3L)).willReturn(session);
        given(messageMapper.selectByConversationIdAndRunId(3L, "run-1")).willReturn(current);
        given(messageMapper.selectByConversationIdOrdered(3L)).willReturn(List.of(current));
        given(eventStore.listConversationEvents(3L)).willReturn(List.of());
        given(resumeMapper.selectHistoricalByIdAndUserId(12L, 7L)).willReturn(resume);

        String prompt = service.build(3L, "run-1").prompt();

        assertThat(prompt).contains("简历目标岗位：前端工程师");
        assertThat(prompt).contains("结构化简历：{\"skills\":[\"Vue\"],\"projects\":[{\"name\":\"校园平台\"}]}");
    }

    @Test
    void includesTheLinkedSuccessfulResearchSummaryInPrompt() {
        ConversationSessionMapper sessionMapper = mock(ConversationSessionMapper.class);
        ConversationMessageMapper messageMapper = mock(ConversationMessageMapper.class);
        ConversationEventStore eventStore = mock(ConversationEventStore.class);
        ResumeMapper resumeMapper = mock(ResumeMapper.class);
        JobResearchTaskMapper taskMapper = mock(JobResearchTaskMapper.class);
        JobMarketSummaryMapper summaryMapper = mock(JobMarketSummaryMapper.class);
        ConversationContextService service = new ConversationContextService(
                sessionMapper, messageMapper, eventStore, resumeMapper, null, taskMapper, summaryMapper);
        ConversationSession session = new ConversationSession();
        session.setUserId(7L);
        session.setJobResearchTaskId(18L);
        ConversationMessage current = new ConversationMessage();
        current.setRunId("run-2");
        current.setContent("给我一份学习路线");
        JobResearchTask task = new JobResearchTask();
        task.setId(18L);
        task.setUserId(7L);
        task.setRole("Java 后端");
        task.setCity("青岛");
        task.setStatus("SUCCEEDED");
        JobMarketSummary summary = new JobMarketSummary();
        summary.setTaskId(18L);
        summary.setSummaryData("{\"requiredSkills\":[\"Java\",\"Spring\"]}");

        given(sessionMapper.selectById(3L)).willReturn(session);
        given(messageMapper.selectByConversationIdAndRunId(3L, "run-2")).willReturn(current);
        given(messageMapper.selectByConversationIdOrdered(3L)).willReturn(List.of(current));
        given(eventStore.listConversationEvents(3L)).willReturn(List.of());
        given(taskMapper.selectById(18L)).willReturn(task);
        given(summaryMapper.selectOne(any())).willReturn(summary);

        String prompt = service.build(3L, "run-2").prompt();

        assertThat(prompt).contains("当前岗位调研：Java 后端 / 青岛");
        assertThat(prompt).contains("岗位调研结论：{\"requiredSkills\":[\"Java\",\"Spring\"]}");
    }
}
