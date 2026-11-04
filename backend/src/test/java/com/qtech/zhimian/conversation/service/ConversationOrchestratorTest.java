package com.qtech.zhimian.conversation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.conversation.agent.AgentEventPublisher;
import com.qtech.zhimian.conversation.entity.ConversationMessage;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.conversation.web.AgentEventType;
import com.qtech.zhimian.job.entity.JobResearchTask;
import com.qtech.zhimian.job.mapper.JobResearchTaskMapper;
import com.qtech.zhimian.resume.mapper.ResumeMapper;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ConversationOrchestratorTest {

    @Mock private ConversationSessionMapper sessionMapper;
    @Mock private ConversationMessageMapper messageMapper;
    @Mock private JobResearchTaskMapper jobTaskMapper;
    @Mock private ResumeMapper resumeMapper;
    @Mock private ConversationRunDispatcher dispatcher;
    @Mock private AgentEventPublisher publisher;

    @Test
    void listsAStablePageWithLookaheadAndOpaqueCursor() {
        LocalDateTime createdAt = LocalDateTime.of(2026, 8, 7, 10, 0);
        ConversationSession first = ownedSession(20L);
        first.setTitle("最新会话");
        first.setCreatedAt(createdAt);
        ConversationSession second = ownedSession(19L);
        second.setTitle("第二条会话");
        second.setCreatedAt(createdAt);
        ConversationSession lookahead = ownedSession(18L);
        lookahead.setTitle("下一页会话");
        lookahead.setCreatedAt(createdAt.minusMinutes(1));
        given(sessionMapper.selectPageByUserId(7L, null, null, 3))
                .willReturn(List.of(first, second, lookahead));

        ConversationOrchestrator.ConversationPage page = orchestrator().list(7L, 2, null);

        assertThat(page.items()).extracting(ConversationOrchestrator.ConversationSummary::id)
                .containsExactly(20L, 19L);
        assertThat(page.hasMore()).isTrue();
        ConversationCursorCodec.Cursor cursor = new ConversationCursorCodec().decode(page.nextCursor());
        assertThat(cursor.createdAt()).isEqualTo(createdAt);
        assertThat(cursor.id()).isEqualTo(19L);
    }

    @Test
    void createPersistsFirstNaturalLanguageMessageAndExtractsRoleAndCityWithoutResume() {
        ConversationOrchestrator orchestrator = orchestrator();
        assignSessionId();
        given(messageMapper.insertIfAbsent(any(ConversationMessage.class))).willReturn(1);
        when(jobTaskMapper.insert(any(JobResearchTask.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, JobResearchTask.class).setId(88L);
            return 1;
        });

        ConversationOrchestrator.ConversationResult result = orchestrator.create(7L,
                new ConversationOrchestrator.CreateCommand("我想在上海找 Java 后端开发工程师岗位", null, "create-1"));

        assertThat(result.sessionId()).isEqualTo(101L);
        assertThat(result.runId()).startsWith("run-");
        assertThat(result.jobResearchTaskId()).isEqualTo(88L);
        ArgumentCaptor<ConversationSession> session = ArgumentCaptor.forClass(ConversationSession.class);
        verify(sessionMapper).insertIfAbsentForCreation(session.capture());
        assertThat(session.getValue().getTargetRole()).isEqualTo("Java后端开发工程师");
        assertThat(session.getValue().getCity()).isEqualTo("上海");
        assertThat(session.getValue().getResumeId()).isNull();
        ArgumentCaptor<ConversationMessage> message = ArgumentCaptor.forClass(ConversationMessage.class);
        verify(messageMapper).insertIfAbsent(message.capture());
        assertThat(message.getValue().getRole()).isEqualTo("USER");
        assertThat(message.getValue().getContent()).contains("上海");
        assertThat(message.getValue().getMessageSequence()).isEqualTo(1L);
        assertThat(message.getValue().getRunId()).isEqualTo(result.runId());
        assertThat(message.getValue().getIdempotencyKey()).isEqualTo("create-1");
        assertThat(message.getValue().getDispatchStatus()).isEqualTo("PENDING");
        verify(messageMapper, never()).insert(any());
        verify(dispatcher).dispatch(eq(101L), eq(88L), eq(result.runId()), any());
        assertThat(session.getValue().getTemporaryProfileJson()).contains("Java").contains("上海");
    }

    @Test
    void createStartsClarificationRunWithoutResearchTask() {
        assignSessionId();
        given(messageMapper.insertIfAbsent(any(ConversationMessage.class))).willReturn(1);

        ConversationOrchestrator.ConversationResult result = orchestrator().create(7L,
                new ConversationOrchestrator.CreateCommand("Java", null, "create-clarification"));

        assertThat(result.runId()).startsWith("run-");
        assertThat(result.jobResearchTaskId()).isNull();
        verify(messageMapper).insertIfAbsent(any(ConversationMessage.class));
        verify(jobTaskMapper, never()).insert(any());
        verify(dispatcher, never()).dispatch(any(), any(), any(), any());
        verify(publisher).publish(eq(101L), org.mockito.ArgumentMatchers.argThat(event ->
                event.runId().equals(result.runId()) && event.type() == AgentEventType.MESSAGE_DELTA));
    }

    @Test
    void createWithoutIdempotencyKeyUsesRegularSessionAndMessageInserts() {
        when(sessionMapper.insert(any(ConversationSession.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, ConversationSession.class).setId(101L);
            return 1;
        });

        ConversationOrchestrator.ConversationResult result = orchestrator().create(7L,
                new ConversationOrchestrator.CreateCommand("Java", null, "  "));

        assertThat(result.runId()).startsWith("run-");
        verify(sessionMapper).insert(any(ConversationSession.class));
        verify(sessionMapper, never()).insertIfAbsentForCreation(any());
        verify(messageMapper).insert(any(ConversationMessage.class));
        verify(messageMapper, never()).insertIfAbsent(any());
    }

    @Test
    void duplicateInsertWithoutAnIdempotencyWinnerRethrowsTheDatabaseFailure() {
        given(sessionMapper.insertIfAbsentForCreation(any(ConversationSession.class))).willReturn(0);
        given(sessionMapper.selectByUserAndCreationKey(7L, "pending-key")).willReturn(null);

        assertThatThrownBy(() -> orchestrator().create(7L,
                new ConversationOrchestrator.CreateCommand("retry", null, "pending-key")))
                .isInstanceOf(DuplicateKeyException.class);
        verify(sessionMapper, never()).insert(any());
        verify(messageMapper, never()).insert(any());
        verify(messageMapper, never()).insertIfAbsent(any());
    }

    @Test
    void repeatedCreateKeyReturnsPersistedSessionAndFirstRun() {
        AtomicReference<ConversationSession> storedSession = new AtomicReference<>();
        AtomicReference<ConversationMessage> storedMessage = new AtomicReference<>();
        given(sessionMapper.insertIfAbsentForCreation(any(ConversationSession.class))).willAnswer(invocation -> {
            ConversationSession candidate = invocation.getArgument(0);
            candidate.setId(101L);
            return storedSession.compareAndSet(null, candidate) ? 1 : 0;
        });
        given(sessionMapper.selectByUserAndCreationKey(7L, "create-durable"))
                .willAnswer(invocation -> storedSession.get());
        given(messageMapper.insertIfAbsent(any(ConversationMessage.class))).willAnswer(invocation ->
                storedMessage.compareAndSet(null, invocation.getArgument(0)) ? 1 : 0);
        given(messageMapper.selectByConversationIdAndIdempotencyKey(101L, "create-durable"))
                .willAnswer(invocation -> storedMessage.get());
        assignJobTaskId(88L);

        ConversationOrchestrator.ConversationResult first = orchestrator().create(7L,
                new ConversationOrchestrator.CreateCommand("我想在上海找 Java 后端开发工程师岗位", null,
                        " create-durable "));
        ConversationOrchestrator.ConversationResult repeated = orchestrator().create(7L,
                new ConversationOrchestrator.CreateCommand("ignored retry payload", null, "create-durable"));

        assertThat(repeated.sessionId()).isEqualTo(first.sessionId());
        assertThat(repeated.runId()).isEqualTo(first.runId());
        assertThat(repeated.jobResearchTaskId()).isEqualTo(first.jobResearchTaskId());
        verify(sessionMapper, org.mockito.Mockito.times(2)).insertIfAbsentForCreation(any());
        verify(messageMapper).insertIfAbsent(any());
        verify(jobTaskMapper).insert(any());
        verify(dispatcher, org.mockito.Mockito.times(2)).dispatch(any(), any(), any(), any());
    }

    @Test
    void freshOrchestratorReadsDurableCreateWinnerWithoutRepeatingSideEffects() {
        AtomicReference<ConversationSession> storedSession = new AtomicReference<>();
        AtomicReference<ConversationMessage> storedMessage = new AtomicReference<>();
        given(sessionMapper.insertIfAbsentForCreation(any(ConversationSession.class))).willAnswer(invocation -> {
            ConversationSession candidate = invocation.getArgument(0);
            candidate.setId(101L);
            return storedSession.compareAndSet(null, candidate) ? 1 : 0;
        });
        given(sessionMapper.selectByUserAndCreationKey(7L, "restart-key"))
                .willAnswer(invocation -> storedSession.get());
        given(messageMapper.insertIfAbsent(any(ConversationMessage.class))).willAnswer(invocation ->
                storedMessage.compareAndSet(null, invocation.getArgument(0)) ? 1 : 0);
        given(messageMapper.selectByConversationIdAndIdempotencyKey(101L, "restart-key"))
                .willAnswer(invocation -> storedMessage.get());
        assignJobTaskId(88L);

        ConversationOrchestrator.ConversationResult first = orchestrator().create(7L,
                new ConversationOrchestrator.CreateCommand("我想在上海找 Java 后端开发工程师岗位", null,
                        "restart-key"));
        ConversationOrchestrator.ConversationResult afterRestart = orchestrator().create(7L,
                new ConversationOrchestrator.CreateCommand("retry", null, "restart-key"));

        assertThat(afterRestart.runId()).isEqualTo(first.runId());
        verify(sessionMapper, org.mockito.Mockito.times(2)).insertIfAbsentForCreation(any());
        verify(messageMapper).insertIfAbsent(any());
        verify(dispatcher, org.mockito.Mockito.times(2)).dispatch(any(), any(), any(), any());
    }

    @Test
    void concurrentCreateKeyHasOneWinnerAndLoserReadsCommittedRun() throws Exception {
        AtomicBoolean claimed = new AtomicBoolean();
        AtomicReference<ConversationSession> storedSession = new AtomicReference<>();
        AtomicReference<ConversationMessage> storedMessage = new AtomicReference<>();
        CountDownLatch winnerCompleted = new CountDownLatch(1);
        given(sessionMapper.insertIfAbsentForCreation(any(ConversationSession.class))).willAnswer(invocation -> {
            ConversationSession candidate = invocation.getArgument(0);
            if (claimed.compareAndSet(false, true)) {
                candidate.setId(101L);
                storedSession.set(candidate);
                return 1;
            }
            winnerCompleted.await(1, TimeUnit.SECONDS);
            return 0;
        });
        given(sessionMapper.selectByUserAndCreationKey(7L, "concurrent-create"))
                .willAnswer(invocation -> storedSession.get());
        given(messageMapper.insertIfAbsent(any(ConversationMessage.class))).willAnswer(invocation -> {
            storedMessage.set(invocation.getArgument(0));
            return 1;
        });
        given(messageMapper.selectByConversationIdAndIdempotencyKey(101L, "concurrent-create"))
                .willAnswer(invocation -> storedMessage.get());
        when(sessionMapper.updateById(any(ConversationSession.class))).thenAnswer(invocation -> {
            winnerCompleted.countDown();
            return 1;
        });
        assignJobTaskId(88L);
        ExecutorService callers = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            var first = callers.submit(() -> {
                start.await();
                return orchestrator().create(7L, new ConversationOrchestrator.CreateCommand(
                        "我想在上海找 Java 后端开发工程师岗位", null, "concurrent-create"));
            });
            var second = callers.submit(() -> {
                start.await();
                return orchestrator().create(7L, new ConversationOrchestrator.CreateCommand(
                        "retry", null, "concurrent-create"));
            });
            start.countDown();

            ConversationOrchestrator.ConversationResult firstResult = first.get(2, TimeUnit.SECONDS);
            ConversationOrchestrator.ConversationResult secondResult = second.get(2, TimeUnit.SECONDS);
            assertThat(secondResult.sessionId()).isEqualTo(firstResult.sessionId());
            assertThat(secondResult.runId()).isEqualTo(firstResult.runId());
            verify(messageMapper).insertIfAbsent(any());
            verify(jobTaskMapper).insert(any());
            verify(dispatcher, org.mockito.Mockito.times(2)).dispatch(any(), any(), any(), any());
        } finally {
            callers.shutdownNow();
        }
    }

    @Test
    void sendCreatesTemporaryProfileAndJobTaskThenPublishesRunStatus() {
        ConversationSession session = ownedSession(101L);
        given(sessionMapper.selectById(101L)).willReturn(session);
        when(jobTaskMapper.insert(any(JobResearchTask.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, JobResearchTask.class).setId(88L);
            return 1;
        });
        ConversationOrchestrator orchestrator = orchestrator();

        ConversationOrchestrator.RunResult result = orchestrator.sendMessage(7L, 101L,
                new ConversationOrchestrator.SendCommand("我做过电商订单系统，熟悉 Spring Boot 和 MySQL", "message-1"));

        assertThat(result.runId()).startsWith("run-");
        assertThat(session.getJobResearchTaskId()).isEqualTo(88L);
        assertThat(session.getCurrentRunId()).isEqualTo(result.runId());
        assertThat(session.getStatus()).isEqualTo("RUNNING");
        verify(messageMapper).insertIfAbsent(any(ConversationMessage.class));
        verify(jobTaskMapper).insert(any(JobResearchTask.class));
        verify(dispatcher).dispatch(eq(101L), eq(88L), eq(result.runId()), any());
    }

    @Test
    void repeatedMessageIdempotencyKeyReturnsSameRunWithoutDuplicatingMessageOrRun() {
        ConversationSession session = ownedSession(101L);
        given(sessionMapper.selectById(101L)).willReturn(session);
        AtomicReference<ConversationMessage> stored = new AtomicReference<>();
        given(messageMapper.insertIfAbsent(any(ConversationMessage.class))).willAnswer(invocation -> {
            ConversationMessage candidate = invocation.getArgument(0);
            return stored.compareAndSet(null, candidate) ? 1 : 0;
        });
        given(messageMapper.selectByConversationIdAndIdempotencyKey(101L, "same-key"))
                .willAnswer(invocation -> stored.get());
        when(jobTaskMapper.insert(any(JobResearchTask.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, JobResearchTask.class).setId(88L);
            return 1;
        });
        ConversationOrchestrator orchestrator = orchestrator();

        ConversationOrchestrator.RunResult first = orchestrator.sendMessage(7L, 101L,
                new ConversationOrchestrator.SendCommand("开始调研", "same-key"));
        ConversationOrchestrator.RunResult repeated = orchestrator.sendMessage(7L, 101L,
                new ConversationOrchestrator.SendCommand("开始调研", "same-key"));

        assertThat(repeated.runId()).isEqualTo(first.runId());
        verify(messageMapper, org.mockito.Mockito.times(2)).insertIfAbsent(any(ConversationMessage.class));
        verify(dispatcher, org.mockito.Mockito.times(2)).dispatch(any(), any(), any(), any());
    }

    @Test
    void blankIdempotencyKeysCreateIndependentMessagesWithoutPersistingBlankValues() {
        ConversationSession session = ownedSession(101L);
        given(sessionMapper.selectById(101L)).willReturn(session);
        AtomicLong taskIds = new AtomicLong(88L);
        when(jobTaskMapper.insert(any(JobResearchTask.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, JobResearchTask.class).setId(taskIds.getAndIncrement());
            return 1;
        });
        ConversationOrchestrator orchestrator = orchestrator();

        ConversationOrchestrator.RunResult first = orchestrator.sendMessage(7L, 101L,
                new ConversationOrchestrator.SendCommand("开始调研", "  "));
        ConversationOrchestrator.RunResult second = orchestrator.sendMessage(7L, 101L,
                new ConversationOrchestrator.SendCommand("继续调研", "\t"));

        assertThat(second.runId()).isNotEqualTo(first.runId());
        ArgumentCaptor<ConversationMessage> messages = ArgumentCaptor.forClass(ConversationMessage.class);
        verify(messageMapper, org.mockito.Mockito.times(2)).insert(messages.capture());
        assertThat(messages.getAllValues()).extracting(ConversationMessage::getIdempotencyKey)
                .containsOnlyNulls();
        verify(messageMapper, never()).insertIfAbsent(any());
    }

    @Test
    void freshOrchestratorInstanceReadsPersistedIdempotencyRunWithoutDispatchingAgain() {
        ConversationSession session = ownedSession(101L);
        given(sessionMapper.selectById(101L)).willReturn(session);
        when(jobTaskMapper.insert(any(JobResearchTask.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, JobResearchTask.class).setId(88L);
            return 1;
        });
        AtomicReference<ConversationMessage> persisted = new AtomicReference<>();
        given(messageMapper.insertIfAbsent(any(ConversationMessage.class))).willAnswer(invocation -> {
            ConversationMessage candidate = invocation.getArgument(0);
            return persisted.compareAndSet(null, candidate) ? 1 : 0;
        });
        given(messageMapper.selectByConversationIdAndIdempotencyKey(101L, "durable-key"))
                .willAnswer(invocation -> persisted.get());

        ConversationOrchestrator.RunResult first = orchestrator().sendMessage(7L, 101L,
                new ConversationOrchestrator.SendCommand("开始调研", "durable-key"));
        ConversationOrchestrator.RunResult afterRestart = orchestrator().sendMessage(7L, 101L,
                new ConversationOrchestrator.SendCommand("开始调研", "durable-key"));

        assertThat(first.runId()).startsWith("run-");
        assertThat(afterRestart.runId()).isEqualTo(first.runId());
        verify(dispatcher, org.mockito.Mockito.times(2)).dispatch(any(), any(), any(), any());
    }

    @Test
    void retryingOlderIdempotencyKeyReturnsThatMessagesPersistedResearchTask() {
        ConversationSession session = ownedSession(101L);
        given(sessionMapper.selectById(101L)).willReturn(session);
        Map<String, ConversationMessage> messages = new HashMap<>();
        given(messageMapper.insertIfAbsent(any(ConversationMessage.class))).willAnswer(invocation -> {
            ConversationMessage candidate = invocation.getArgument(0);
            messages.put(candidate.getIdempotencyKey(), candidate);
            return 1;
        });
        given(messageMapper.selectByConversationIdAndIdempotencyKey(eq(101L), any()))
                .willAnswer(invocation -> messages.get(invocation.getArgument(1)));
        AtomicLong taskIds = new AtomicLong(88L);
        when(jobTaskMapper.insert(any(JobResearchTask.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, JobResearchTask.class).setId(taskIds.getAndIncrement());
            return 1;
        });

        ConversationOrchestrator.RunResult runA = orchestrator().sendMessage(7L, 101L,
                new ConversationOrchestrator.SendCommand("调研 A", "key-a"));
        ConversationOrchestrator.RunResult runB = orchestrator().sendMessage(7L, 101L,
                new ConversationOrchestrator.SendCommand("调研 B", "key-b"));
        ConversationOrchestrator.RunResult retriedA = orchestrator().sendMessage(7L, 101L,
                new ConversationOrchestrator.SendCommand("重试 A", "key-a"));

        assertThat(runA.jobResearchTaskId()).isEqualTo(88L);
        assertThat(runB.jobResearchTaskId()).isEqualTo(89L);
        assertThat(retriedA.runId()).isEqualTo(runA.runId());
        assertThat(retriedA.jobResearchTaskId()).isEqualTo(runA.jobResearchTaskId());
        verify(messageMapper, org.mockito.Mockito.times(2)).updateById(any(ConversationMessage.class));
    }

    @Test
    void createRejectsResumeNotOwnedByAuthenticatedUserBeforeCreatingSession() {
        given(resumeMapper.selectByIdAndUserId(44L, 7L)).willReturn(null);

        assertThatThrownBy(() -> orchestrator().create(7L,
                new ConversationOrchestrator.CreateCommand("我想找后端岗位", 44L, null)))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo("RESUME_NOT_FOUND"));
        verify(sessionMapper, never()).insert(any());
        verify(sessionMapper, never()).insertIfAbsentForCreation(any());
    }

    @Test
    void concurrentSameKeyRedispatchesThePersistedRunForLeaseDeduplication() throws Exception {
        AtomicBoolean claimed = new AtomicBoolean();
        AtomicReference<ConversationMessage> persisted = new AtomicReference<>();
        CountDownLatch winnerPersistedTask = new CountDownLatch(1);
        given(messageMapper.insertIfAbsent(any(ConversationMessage.class)))
                .willAnswer(invocation -> {
                    ConversationMessage candidate = invocation.getArgument(0);
                    if (claimed.compareAndSet(false, true) && persisted.compareAndSet(null, candidate)) {
                        return 1;
                    }
                    winnerPersistedTask.await(1, TimeUnit.SECONDS);
                    return 0;
                });
        when(messageMapper.updateById(any(ConversationMessage.class))).thenAnswer(invocation -> {
            winnerPersistedTask.countDown();
            return 1;
        });
        given(messageMapper.selectByConversationIdAndIdempotencyKey(101L, "concurrent-key"))
                .willAnswer(invocation -> persisted.get());
        when(jobTaskMapper.insert(any(JobResearchTask.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, JobResearchTask.class).setId(88L);
            return 1;
        });
        given(sessionMapper.selectById(101L)).willAnswer(invocation -> ownedSession(101L));
        ExecutorService callers = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            var first = callers.submit(() -> { start.await(); return orchestrator().sendMessage(7L, 101L,
                    new ConversationOrchestrator.SendCommand("开始调研", "concurrent-key")); });
            var second = callers.submit(() -> { start.await(); return orchestrator().sendMessage(7L, 101L,
                    new ConversationOrchestrator.SendCommand("开始调研", "concurrent-key")); });
            start.countDown();

            String firstRunId = first.get(1, TimeUnit.SECONDS).runId();
            String secondRunId = second.get(1, TimeUnit.SECONDS).runId();
            assertThat(firstRunId).isNotBlank();
            assertThat(secondRunId).isEqualTo(firstRunId);
            verify(dispatcher, org.mockito.Mockito.times(2)).dispatch(any(), any(), any(), any());
            verify(jobTaskMapper).insert(any(JobResearchTask.class));
        } finally {
            callers.shutdownNow();
        }
    }

    @Test
    void duplicateCreationRollsBackBeforeRestoringAndRedispatchingThePersistedWinner() {
        TransactionOperations transactions = org.mockito.Mockito.mock(TransactionOperations.class);
        given(transactions.execute(any())).willAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            TransactionCallback<Object> callback = invocation.getArgument(0);
            return callback.doInTransaction(org.mockito.Mockito.mock(TransactionStatus.class));
        });
        given(sessionMapper.insertIfAbsentForCreation(any(ConversationSession.class)))
                .willThrow(new DuplicateKeyException("duplicate creation key"));
        ConversationSession persistedSession = ownedSession(101L);
        persistedSession.setCreationIdempotencyKey("crash-window");
        given(sessionMapper.selectByUserAndCreationKey(7L, "crash-window")).willReturn(persistedSession);
        ConversationMessage persistedMessage = new ConversationMessage();
        persistedMessage.setConversationId(101L);
        persistedMessage.setContent("我想在上海找 Java 后端岗位");
        persistedMessage.setRunId("run-persisted");
        persistedMessage.setJobResearchTaskId(88L);
        persistedMessage.setDispatchStatus("PENDING");
        given(messageMapper.selectByConversationIdAndIdempotencyKey(101L, "crash-window"))
                .willReturn(persistedMessage);
        ConversationOrchestrator orchestrator = new ConversationOrchestrator(sessionMapper, messageMapper,
                jobTaskMapper, dispatcher, publisher, new TemporaryProfileService(new ObjectMapper()), resumeMapper,
                transactions);

        ConversationOrchestrator.ConversationResult restored = orchestrator.create(7L,
                new ConversationOrchestrator.CreateCommand("retry", null, "crash-window"));

        assertThat(restored.sessionId()).isEqualTo(101L);
        assertThat(restored.runId()).isEqualTo("run-persisted");
        verify(transactions, org.mockito.Mockito.times(2)).execute(any());
        verify(dispatcher).dispatch(101L, 88L, "run-persisted", "我想在上海找 Java 后端岗位");
        verify(messageMapper, never()).insert(any());
        verify(jobTaskMapper, never()).insert(any());
    }

    @Test
    void languageSkillWithoutJobTitleKeepsTargetRoleEmptyAndAsksForRole() {
        ConversationSession session = new ConversationSession();
        session.setId(101L);
        session.setUserId(7L);
        session.setStatus("ACTIVE");
        given(sessionMapper.selectById(101L)).willReturn(session);
        given(messageMapper.insertIfAbsent(any(ConversationMessage.class))).willReturn(1);

        ConversationOrchestrator.RunResult result = orchestrator().sendMessage(7L, 101L,
                new ConversationOrchestrator.SendCommand("我在上海，熟悉 Java", "skill-only"));

        assertThat(session.getCity()).isEqualTo("上海");
        assertThat(session.getTargetRole()).isNull();
        assertThat(session.getTemporaryProfileJson()).contains("Java");
        assertThat(result.jobResearchTaskId()).isNull();
        verify(jobTaskMapper, never()).insert(any());
        verify(dispatcher, never()).dispatch(any(), any(), any(), any());
        verify(publisher).publish(eq(101L), org.mockito.ArgumentMatchers.argThat(event ->
                event.type() == AgentEventType.MESSAGE_DELTA));
    }

    @Test
    void differentIdempotencyKeyCanRetryAfterCommittedDispatchRejection() {
        AgentRunService failingRunService = org.mockito.Mockito.mock(AgentRunService.class);
        org.mockito.Mockito.doThrow(new IllegalStateException("executor rejected")).when(failingRunService)
                .run(any(), any(), any(), any(), any());
        ConversationDispatchLeaseService leases = org.mockito.Mockito.mock(ConversationDispatchLeaseService.class);
        given(leases.claim(eq(101L), any())).willReturn("owner-a", "owner-b");
        given(leases.releaseAndRestoreSession(eq(101L), any(), any())).willReturn(true);
        ConversationRunDispatcher failingDispatcher = new ConversationRunDispatcher(failingRunService, leases);
        ConversationSession session = ownedSession(101L);
        given(sessionMapper.selectById(101L)).willReturn(session);
        given(messageMapper.insertIfAbsent(any(ConversationMessage.class))).willReturn(1, 1);
        when(jobTaskMapper.insert(any(JobResearchTask.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, JobResearchTask.class).setId(88L);
            return 1;
        });
        ConversationOrchestrator orchestrator = new ConversationOrchestrator(sessionMapper, messageMapper,
                jobTaskMapper, failingDispatcher, publisher, new TemporaryProfileService(new ObjectMapper()),
                resumeMapper);

        assertThatThrownBy(() -> orchestrator.sendMessage(7L, 101L,
                new ConversationOrchestrator.SendCommand("开始调研", "failure-1")))
                .isInstanceOf(ConversationRunDispatcher.DispatchRejectedException.class);
        assertThatThrownBy(() -> orchestrator.sendMessage(7L, 101L,
                new ConversationOrchestrator.SendCommand("再次调研", "failure-2")))
                .isInstanceOf(ConversationRunDispatcher.DispatchRejectedException.class);

        verify(failingRunService, org.mockito.Mockito.times(2)).run(eq(101L), eq(88L), any(), any(), any());
        verify(leases, org.mockito.Mockito.times(2)).releaseAndRestoreSession(eq(101L), any(), any());
        verify(publisher, never()).publish(eq(101L), any());
    }

    @Test
    void sendRejectsAnotherUsersSession() {
        ConversationSession session = ownedSession(101L);
        session.setUserId(9L);
        given(sessionMapper.selectById(101L)).willReturn(session);

        assertThatThrownBy(() -> orchestrator().sendMessage(7L, 101L,
                new ConversationOrchestrator.SendCommand("开始调研", "key")))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo("CONVERSATION_NOT_FOUND"));
        verify(messageMapper, never()).insert(any());
        verify(messageMapper, never()).insertIfAbsent(any());
    }

    private ConversationOrchestrator orchestrator() {
        return new ConversationOrchestrator(sessionMapper, messageMapper, jobTaskMapper, dispatcher, publisher,
                new TemporaryProfileService(new ObjectMapper()), resumeMapper);
    }

    private void assignSessionId() {
        AtomicLong id = new AtomicLong(101L);
        when(sessionMapper.insertIfAbsentForCreation(any(ConversationSession.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, ConversationSession.class).setId(id.get());
            return 1;
        });
    }

    private void assignJobTaskId(Long id) {
        when(jobTaskMapper.insert(any(JobResearchTask.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, JobResearchTask.class).setId(id);
            return 1;
        });
    }

    private ConversationSession ownedSession(Long id) {
        ConversationSession session = new ConversationSession();
        session.setId(id);
        session.setUserId(7L);
        session.setStatus("ACTIVE");
        session.setTargetRole("Java后端开发工程师");
        session.setCity("上海");
        return session;
    }
}
