package com.qtech.zhimian.interview.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;

import com.baomidou.mybatisplus.annotation.TableField;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.interview.entity.InterviewSession;
import com.qtech.zhimian.interview.entity.InterviewTurn;
import com.qtech.zhimian.interview.mapper.InterviewSessionMapper;
import com.qtech.zhimian.interview.mapper.InterviewTurnMapper;
import com.qtech.zhimian.ai.StructuredAiClient;
import com.qtech.zhimian.ai.InterviewQuestionSet;
import com.qtech.zhimian.ai.TurnEvaluation;
import com.qtech.zhimian.resume.entity.Resume;
import com.qtech.zhimian.resume.mapper.ResumeMapper;
import com.qtech.zhimian.job.entity.JobMarketSummary;
import com.qtech.zhimian.job.entity.JobResearchTask;
import com.qtech.zhimian.job.mapper.JobMarketSummaryMapper;
import com.qtech.zhimian.job.mapper.JobResearchTaskMapper;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import com.qtech.zhimian.conversation.service.TemporaryProfileService;
import java.util.concurrent.atomic.AtomicReference;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class InterviewServiceTest {

    @Mock private InterviewSessionMapper sessionMapper;
    @Mock private InterviewTurnMapper turnMapper;
    @Mock private StructuredAiClient aiClient;
    @Mock private ResumeMapper resumeMapper;
    @Mock private JobResearchTaskMapper taskMapper;
    @Mock private JobMarketSummaryMapper summaryMapper;
    @Mock private ConversationSessionMapper conversationMapper;

    @Test
    void createsInterviewDirectlyFromConversationWithoutJobResearch() {
        ConversationSession conversation = new ConversationSession();
        conversation.setId(21L);
        conversation.setUserId(1L);
        conversation.setTargetRole("Java 后端实习岗");
        conversation.setTemporaryProfileJson("{\"skills\":[\"Java\"]}");
        given(conversationMapper.selectById(21L)).willReturn(conversation);
        given(aiClient.call(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq(InterviewQuestionSet.class)))
                .willReturn(new InterviewQuestionSet(List.of(
                        new InterviewQuestionSet.Question("请介绍一个项目。", "项目", 2))));
        given(turnMapper.selectList(any())).willReturn(List.of());
        AtomicReference<InterviewSession> inserted = captureInsertedSession();
        InterviewService service = serviceWithConversationSupport();

        InterviewService.SessionResult result = service.create(1L, null, 21L, null);

        assertThat(result.conversationId()).isEqualTo(21L);
        assertThat(result.jobResearchTaskId()).isNull();
        assertThat(inserted.get().getJobResearchTaskId()).isNull();
        verify(taskMapper, never()).selectById(any());
        verify(summaryMapper, never()).selectOne(any());
    }

    @Test
    void usesConversationJobResearchTaskWhenRequestOmitsTaskId() {
        ConversationSession conversation = new ConversationSession();
        conversation.setId(21L);
        conversation.setUserId(1L);
        conversation.setTargetRole("Java backend internship");
        conversation.setTemporaryProfileJson("{\"skills\":[\"Java\"]}");
        conversation.setJobResearchTaskId(9L);
        given(conversationMapper.selectById(21L)).willReturn(conversation);
        prepareCreateDependencies();
        AtomicReference<InterviewSession> inserted = captureInsertedSession();
        InterviewService service = serviceWithConversationSupport();

        InterviewService.SessionResult result = service.create(1L, null, 21L, null);

        assertThat(result.jobResearchTaskId()).isEqualTo(9L);
        assertThat(inserted.get().getJobResearchTaskId()).isEqualTo(9L);
        verify(taskMapper).selectById(9L);
        verify(aiClient).call(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.argThat(input -> input.contains("requiredSkills")),
                org.mockito.ArgumentMatchers.eq(InterviewQuestionSet.class));
    }

    @Test
    void createsInterviewFromConversationWithoutSavedResume() {
        ConversationSession conversation = new ConversationSession();
        conversation.setId(21L);
        conversation.setUserId(1L);
        conversation.setJobResearchTaskId(10L);
        conversation.setTargetRole("Java 后端实习岗");
        conversation.setTemporaryProfileJson("{\"skills\":[\"Java\"]}");
        given(conversationMapper.selectById(21L)).willReturn(conversation);
        prepareCreateDependencies();
        AtomicReference<InterviewSession> inserted = captureInsertedSession();
        InterviewService service = serviceWithConversationSupport();

        InterviewService.SessionResult result = service.create(1L, null, 21L, 9L);

        assertThat(result.resumeId()).isNull();
        assertThat(result.conversationId()).isEqualTo(21L);
        assertThat(result.jobResearchTaskId()).isEqualTo(9L);
        assertThat(inserted.get().getConversationId()).isEqualTo(21L);
    }

    @Test
    void stillCreatesInterviewFromSavedResume() {
        ConversationSession conversation = new ConversationSession();
        conversation.setId(21L);
        conversation.setUserId(1L);
        conversation.setTargetRole("Java 后端实习岗");
        given(conversationMapper.selectById(21L)).willReturn(conversation);
        given(resumeMapper.selectByIdAndUserId(7L, 1L)).willReturn(resume());
        prepareCreateDependencies();
        AtomicReference<InterviewSession> inserted = captureInsertedSession();
        InterviewService service = serviceWithConversationSupport();

        InterviewService.SessionResult result = service.create(1L, 7L, 21L, 9L);

        assertThat(result.resumeId()).isEqualTo(7L);
        assertThat(result.conversationId()).isEqualTo(21L);
        assertThat(inserted.get().getResumeId()).isEqualTo(7L);
        verify(aiClient).call(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.argThat(input -> input.contains("\"skills\":[\"Java\"]")),
                org.mockito.ArgumentMatchers.eq(InterviewQuestionSet.class));
    }

    @Test
    void doesNotCreateMoreThanTenTurns() {
        InterviewSession session = sessionWithTenTurns();
        given(sessionMapper.selectById(8L)).willReturn(session);
        given(turnMapper.selectList(any())).willReturn(turns(10, true));
        InterviewService service = service();

        assertThatThrownBy(() -> service.submitAnswer(1L, 8L, "我通过缓存优化了热点数据访问性能。"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("本场面试已达到题目上限");
    }

    @Test
    void rejectsAnswerAfterInterviewCompleted() {
        InterviewSession session = sessionWithTenTurns();
        session.setStatus("COMPLETED");
        given(sessionMapper.selectById(8L)).willReturn(session);
        InterviewService service = service();

        assertThatThrownBy(() -> service.submitAnswer(1L, 8L, "我通过缓存优化了热点数据访问性能。"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("面试已完成，不能继续作答");
    }

    @Test
    void allowsAnsweringTenthTurnWithoutCreatingFollowUp() {
        InterviewSession session = sessionWithTenTurns();
        given(sessionMapper.selectById(8L)).willReturn(session);
        given(turnMapper.selectList(any())).willReturn(turnsWithLastPending());
        Resume resume = new Resume();
        resume.setId(7L);
        resume.setUserId(1L);
        resume.setStructuredData("{\"skills\":[\"Java\"]}");
        JobMarketSummary summary = new JobMarketSummary();
        summary.setSummaryData("{\"requiredSkills\":[\"Redis\"]}");
        given(resumeMapper.selectByIdAndUserId(7L, 1L)).willReturn(resume);
        given(summaryMapper.selectOne(any())).willReturn(summary);
        given(aiClient.call(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq(TurnEvaluation.class)))
                .willReturn(new TurnEvaluation(80, List.of("表达清晰"), List.of(), "回答完整", true));
        InterviewService service = service();

        service.submitAnswer(1L, 8L, "我通过缓存优化了热点数据访问性能。" );

        org.mockito.Mockito.verify(turnMapper).updateById(any(InterviewTurn.class));
        org.mockito.Mockito.verify(turnMapper, org.mockito.Mockito.never()).insert(any(InterviewTurn.class));
    }

    @Test
    void createsOnlyOneFollowUpAcrossSession() {
        InterviewSession session = sessionWithTenTurns();
        given(sessionMapper.selectById(8L)).willReturn(session);
        List<InterviewTurn> currentTurns = turns(2, true);
        currentTurns.get(1).setAnswerText(null);
        currentTurns.get(0).setFollowUp(true);
        given(turnMapper.selectList(any())).willReturn(currentTurns);
        given(resumeMapper.selectByIdAndUserId(7L, 1L)).willReturn(resume());
        given(summaryMapper.selectOne(any())).willReturn(summary());
        given(aiClient.call(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq(TurnEvaluation.class)))
                .willReturn(new TurnEvaluation(80, List.of("表达清晰"), List.of(), "回答完整", true));
        InterviewService service = service();

        service.submitAnswer(1L, 8L, "我通过缓存优化了热点数据访问性能。");

        org.mockito.Mockito.verify(turnMapper, org.mockito.Mockito.never()).insert(any(InterviewTurn.class));
    }

    @Test
    void rejectsFinishBeforeFiveAnswers() {
        InterviewSession session = sessionWithTenTurns();
        given(sessionMapper.selectById(8L)).willReturn(session);
        given(turnMapper.selectList(any())).willReturn(turns(4, true));
        InterviewService service = service();

        assertThatThrownBy(() -> service.finish(1L, 8L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("至少完成 5 题后才能生成报告");
    }

    @Test
    void mapsFollowUpToManualSchemaColumn() throws NoSuchFieldException {
        TableField mapping = InterviewTurn.class.getDeclaredField("followUp").getAnnotation(TableField.class);

        assertThat(mapping).isNotNull();
        assertThat(mapping.value()).isEqualTo("is_follow_up");
    }

    private InterviewService service() {
        return new InterviewService(sessionMapper, turnMapper, resumeMapper, taskMapper, summaryMapper, aiClient,
                new ObjectMapper());
    }

    private InterviewService serviceWithConversationSupport() {
        return new InterviewService(sessionMapper, turnMapper, resumeMapper, taskMapper, summaryMapper, aiClient,
                new ObjectMapper(), conversationMapper, new TemporaryProfileService(new ObjectMapper()));
    }

    private void prepareCreateDependencies() {
        JobResearchTask task = new JobResearchTask();
        task.setId(9L);
        task.setUserId(1L);
        task.setStatus("SUCCEEDED");
        given(taskMapper.selectById(9L)).willReturn(task);
        given(summaryMapper.selectOne(any())).willReturn(summary());
        given(aiClient.call(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq(InterviewQuestionSet.class)))
                .willReturn(new InterviewQuestionSet(List.of(
                        new InterviewQuestionSet.Question("请介绍一个项目。", "项目", 2))));
        given(turnMapper.selectList(any())).willReturn(List.of());
    }

    private AtomicReference<InterviewSession> captureInsertedSession() {
        AtomicReference<InterviewSession> inserted = new AtomicReference<>();
        given(sessionMapper.insert(any(InterviewSession.class))).willAnswer(invocation -> {
            InterviewSession session = invocation.getArgument(0);
            session.setId(8L);
            inserted.set(session);
            return 1;
        });
        given(sessionMapper.selectById(8L)).willAnswer(invocation -> inserted.get());
        return inserted;
    }

    private InterviewSession sessionWithTenTurns() {
        InterviewSession session = new InterviewSession();
        session.setId(8L);
        session.setUserId(1L);
        session.setResumeId(7L);
        session.setJobResearchTaskId(9L);
        session.setStatus("IN_PROGRESS");
        return session;
    }

    private List<InterviewTurn> turns(int count, boolean answered) {
        return java.util.stream.IntStream.rangeClosed(1, count).mapToObj(number -> {
            InterviewTurn turn = new InterviewTurn();
            turn.setId((long) number);
            turn.setTurnNo(number);
            turn.setQuestionText("问题 " + number);
            turn.setAnswerText(answered ? "已有回答" : null);
            return turn;
        }).toList();
    }

    private List<InterviewTurn> turnsWithLastPending() {
        return java.util.stream.IntStream.rangeClosed(1, 10).mapToObj(number -> {
            InterviewTurn turn = new InterviewTurn();
            turn.setId((long) number);
            turn.setTurnNo(number);
            turn.setQuestionText("问题 " + number);
            turn.setAnswerText(number == 10 ? null : "已有回答");
            return turn;
        }).toList();
    }

    private Resume resume() {
        Resume resume = new Resume();
        resume.setId(7L);
        resume.setUserId(1L);
        resume.setStructuredData("{\"skills\":[\"Java\"]}");
        return resume;
    }

    private JobMarketSummary summary() {
        JobMarketSummary summary = new JobMarketSummary();
        summary.setSummaryData("{\"requiredSkills\":[\"Redis\"]}");
        return summary;
    }
}
