package com.qtech.zhimian.conversation.service;

import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.conversation.agent.AgentEventPublisher;
import com.qtech.zhimian.conversation.entity.ConversationMessage;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import com.qtech.zhimian.conversation.web.SaveTemporaryProfileRequest;
import com.qtech.zhimian.job.mapper.JobResearchTaskMapper;
import com.qtech.zhimian.resume.mapper.ResumeMapper;
import com.qtech.zhimian.resume.service.ResumeService;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Persists a conversation turn before dispatching the externally visible agent run. */
@Service
public class ConversationOrchestrator {
    private static final int TITLE_LENGTH = 28;
    private static final ConversationCursorCodec CURSOR_CODEC = new ConversationCursorCodec();
    private final ConversationSessionMapper sessionMapper;
    private final ConversationMessageMapper messageMapper;
    private final JobResearchTaskMapper jobTaskMapper;
    private final ConversationRunDispatcher dispatcher;
    private final TemporaryProfileService temporaryProfileService;
    private final ResumeMapper resumeMapper;
    private final TransactionOperations transactions;

    public ConversationOrchestrator(ConversationSessionMapper sessionMapper, ConversationMessageMapper messageMapper,
            JobResearchTaskMapper jobTaskMapper, ConversationRunDispatcher dispatcher, AgentEventPublisher publisher,
            TemporaryProfileService temporaryProfileService, ResumeMapper resumeMapper) {
        this(sessionMapper, messageMapper, jobTaskMapper, dispatcher, publisher, temporaryProfileService, resumeMapper,
                (TransactionOperations) null);
    }

    @Autowired
    public ConversationOrchestrator(ConversationSessionMapper sessionMapper, ConversationMessageMapper messageMapper,
            JobResearchTaskMapper jobTaskMapper, ConversationRunDispatcher dispatcher, AgentEventPublisher publisher,
            TemporaryProfileService temporaryProfileService, ResumeMapper resumeMapper,
            PlatformTransactionManager transactionManager) {
        this(sessionMapper, messageMapper, jobTaskMapper, dispatcher, publisher, temporaryProfileService, resumeMapper,
                requiresNewTransactions(transactionManager));
    }

    ConversationOrchestrator(ConversationSessionMapper sessionMapper, ConversationMessageMapper messageMapper,
            JobResearchTaskMapper jobTaskMapper, ConversationRunDispatcher dispatcher, AgentEventPublisher publisher,
            TemporaryProfileService temporaryProfileService, ResumeMapper resumeMapper,
            TransactionOperations transactions) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.jobTaskMapper = jobTaskMapper;
        this.dispatcher = dispatcher;
        this.temporaryProfileService = temporaryProfileService;
        this.resumeMapper = resumeMapper;
        this.transactions = transactions;
    }

    public ConversationResult create(Long userId, CreateCommand command) {
        try {
            return inTransaction(() -> createInTransaction(userId, command));
        } catch (CreationDuplicateException exception) {
            RestoredConversation restored = inTransaction(() -> restoreCreatedConversation(userId,
                    exception.creationKey, exception.duplicateCause));
            dispatchRestored(restored.dispatch());
            return restored.result();
        }
    }

    private ConversationResult createInTransaction(Long userId, CreateCommand command) {
        if (command.resumeId() != null && resumeMapper.selectByIdAndUserId(command.resumeId(), userId) == null) {
            throw new BusinessException("RESUME_NOT_FOUND", "Resume does not exist");
        }
        String creationKey = normalizeIdempotencyKey(command.idempotencyKey());
        ConversationSession session = new ConversationSession();
        session.setUserId(userId);
        session.setTitle(titleFrom(command.message()));
        session.setStatus("ACTIVE");
        session.setResumeId(command.resumeId());
        attachResearchContext(userId, session, command.jobResearchTaskId());
        temporaryProfileService.attachJobDescription(session, command.jobDescription(), command.jobDescriptionName());
        session.setCreationIdempotencyKey(creationKey);
        if (creationKey == null) {
            sessionMapper.insert(session);
        } else {
            try {
                if (sessionMapper.insertIfAbsentForCreation(session) == 0) {
                    throw new DuplicateKeyException("Conversation creation key already exists");
                }
            } catch (DuplicateKeyException exception) {
                throw new CreationDuplicateException(creationKey, exception);
            }
        }
        RunResult run = processMessage(session, command.message(), creationKey);
        return new ConversationResult(session.getId(), session.getStatus(), session.getTargetRole(), session.getCity(),
                session.getResumeId(), run.runId(), run.jobResearchTaskId(), run.messageId());
    }

    public RunResult sendMessage(Long userId, Long conversationId, SendCommand command) {
        try {
            return inTransaction(() -> sendMessageInTransaction(userId, conversationId, command));
        } catch (MessageDuplicateException exception) {
            RestoredRun restored = inTransaction(() -> restoreMessage(userId, exception.conversationId,
                    exception.idempotencyKey, exception.duplicateCause));
            dispatchRestored(restored.dispatch());
            return restored.result();
        }
    }

    private RunResult sendMessageInTransaction(Long userId, Long conversationId, SendCommand command) {
        sessionMapper.lockById(conversationId);
        ConversationSession session = requireOwnership(userId, conversationId);
        applyMaterials(userId, session, command.resumeId(), command.jobDescription(), command.jobDescriptionName(),
                command.jobResearchTaskId());
        return processMessage(session, command.message(), command.idempotencyKey());
    }

    private void applyMaterials(Long userId, ConversationSession session, Long resumeId,
            String jobDescription, String jobDescriptionName, Long jobResearchTaskId) {
        if (resumeId != null) {
            if (resumeMapper.selectByIdAndUserId(resumeId, userId) == null) {
                throw new BusinessException("RESUME_NOT_FOUND", "Resume does not exist");
            }
            session.setResumeId(resumeId);
        }
        temporaryProfileService.attachJobDescription(session, jobDescription, jobDescriptionName);
        attachResearchContext(userId, session, jobResearchTaskId);
    }

    private void attachResearchContext(Long userId, ConversationSession session, Long taskId) {
        if (taskId == null) {
            return;
        }
        com.qtech.zhimian.job.entity.JobResearchTask task = jobTaskMapper.selectById(taskId);
        if (task == null || !userId.equals(task.getUserId())) {
            throw new BusinessException("JOB_RESEARCH_NOT_FOUND", "岗位调研不存在");
        }
        if (!"SUCCEEDED".equals(task.getStatus())) {
            throw new BusinessException("JOB_RESEARCH_NOT_READY", "岗位调研尚未完成");
        }
        session.setJobResearchTaskId(taskId);
    }

    private RunResult processMessage(ConversationSession session, String content, String commandIdempotencyKey) {
        String runId = "run-" + UUID.randomUUID();
        String idempotencyKey = normalizeIdempotencyKey(commandIdempotencyKey);
        ConversationMessage message = newMessage(session.getId(), content, nextMessageSequence(session.getId()),
                runId, idempotencyKey);
        if (idempotencyKey != null) {
            try {
                if (messageMapper.insertIfAbsent(message) == 0) {
                    throw new DuplicateKeyException("Conversation message idempotency key already exists");
                }
            } catch (DuplicateKeyException exception) {
                throw new MessageDuplicateException(session.getId(), idempotencyKey, exception);
            }
        } else {
            messageMapper.insert(message);
        }

        temporaryProfileService.update(session, content);
        message.setDispatchStatus("PENDING");
        messageMapper.updateById(message);
        session.setCurrentRunId(runId);
        session.setStatus("RUNNING");
        sessionMapper.updateById(session);
        dispatchAfterCommit(session.getId(), null, runId, content);
        return new RunResult(runId, null, message.getId());
    }

    public ConversationSession requireOwnership(Long userId, Long conversationId) {
        ConversationSession session = sessionMapper.selectById(conversationId);
        if (session == null || !userId.equals(session.getUserId())) {
            throw new BusinessException("CONVERSATION_NOT_FOUND", "Conversation does not exist");
        }
        return session;
    }

    public ConversationPage list(Long userId, int limit, String cursor) {
        if (limit < 1 || limit > 50) {
            throw new BusinessException("VALIDATION_ERROR", "每页数量必须在 1 到 50 之间");
        }
        ConversationCursorCodec.Cursor boundary = cursor == null || cursor.isBlank()
                ? null : CURSOR_CODEC.decode(cursor);
        List<ConversationSession> rows = sessionMapper.selectPageByUserId(userId,
                boundary == null ? null : boundary.createdAt(),
                boundary == null ? null : boundary.id(), limit + 1);
        boolean hasMore = rows.size() > limit;
        List<ConversationSummary> items = rows.stream().limit(limit)
                .map(this::toSummary)
                .toList();
        String nextCursor = hasMore && !items.isEmpty()
                ? CURSOR_CODEC.encode(items.getLast().createdAt(), items.getLast().id())
                : null;
        return new ConversationPage(items, nextCursor, hasMore);
    }

    private ConversationSummary toSummary(ConversationSession session) {
        return new ConversationSummary(session.getId(), session.getTitle(), session.getStatus(),
                session.getCreatedAt());
    }

    public ResumeService.ResumeResult saveTemporaryProfile(Long userId, Long conversationId,
            SaveTemporaryProfileRequest request) {
        ConversationSession session = requireOwnership(userId, conversationId);
        ResumeService.ResumeResult saved = temporaryProfileService.save(userId, session, request);
        session.setResumeId(saved.id());
        sessionMapper.updateById(session);
        return saved;
    }

    public void discardTemporaryProfile(Long userId, Long conversationId) {
        ConversationSession session = requireOwnership(userId, conversationId);
        temporaryProfileService.discard(session);
        sessionMapper.clearTemporaryProfile(conversationId);
    }

    private RestoredConversation restoreCreatedConversation(Long userId, String creationKey,
            DuplicateKeyException duplicateCause) {
        ConversationSession session = sessionMapper.selectByUserAndCreationKey(userId, creationKey);
        if (session == null) {
            throw duplicateCause;
        }
        ConversationMessage message = messageMapper.selectByConversationIdAndIdempotencyKey(session.getId(),
                creationKey);
        if (message == null || message.getRunId() == null) {
            throw duplicateCause;
        }
        ConversationResult result = new ConversationResult(session.getId(), session.getStatus(),
                session.getTargetRole(), session.getCity(), session.getResumeId(), message.getRunId(),
                message.getJobResearchTaskId(), message.getId());
        return new RestoredConversation(result, restoredDispatch(session.getId(), message));
    }

    private RestoredRun restoreMessage(Long userId, Long conversationId, String idempotencyKey,
            DuplicateKeyException duplicateCause) {
        ConversationSession session = requireOwnership(userId, conversationId);
        ConversationMessage message = messageMapper.selectByConversationIdAndIdempotencyKey(conversationId,
                idempotencyKey);
        if (message == null || message.getRunId() == null) {
            throw duplicateCause;
        }
        return new RestoredRun(new RunResult(message.getRunId(), message.getJobResearchTaskId(), message.getId()),
                restoredDispatch(session.getId(), message));
    }

    private DispatchCommand restoredDispatch(Long conversationId, ConversationMessage message) {
        if (message.getDispatchStatus() == null || "COMPLETED".equals(message.getDispatchStatus())) {
            return null;
        }
        return new DispatchCommand(conversationId, message.getJobResearchTaskId(), message.getRunId(),
                message.getContent());
    }

    private void dispatchRestored(DispatchCommand dispatch) {
        if (dispatch != null) {
            dispatcher.dispatch(dispatch.conversationId(), dispatch.taskId(), dispatch.runId(), dispatch.message());
        }
    }

    private void dispatchAfterCommit(Long conversationId, Long taskId, String runId, String message) {
        Runnable dispatch = () -> dispatcher.dispatch(conversationId, taskId, runId, message);
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatch.run();
                }
            });
        } else {
            dispatch.run();
        }
    }

    private ConversationMessage newMessage(Long conversationId, String content, long sequence, String runId,
            String idempotencyKey) {
        ConversationMessage message = new ConversationMessage();
        message.setConversationId(conversationId);
        message.setRole("USER");
        message.setContent(content);
        message.setMessageSequence(sequence);
        message.setRunId(runId);
        message.setIdempotencyKey(idempotencyKey);
        message.setTimestamp(Instant.now());
        return message;
    }

    private long nextMessageSequence(Long conversationId) {
        Long maximum = messageMapper.selectMaxSequence(conversationId);
        return maximum == null ? 1L : maximum + 1L;
    }

    private String normalizeIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null) {
            return null;
        }
        String normalized = idempotencyKey.trim();
        return normalized.isEmpty() ? null : normalized;
    }

    private String titleFrom(String message) {
        String normalized = message == null ? "" : message.strip().replaceAll("\\s+", " ");
        if (normalized.isEmpty()) {
            return "新对话";
        }
        return normalized.length() <= TITLE_LENGTH ? normalized : normalized.substring(0, TITLE_LENGTH) + "…";
    }

    private <T> T inTransaction(Supplier<T> operation) {
        if (transactions == null) {
            return operation.get();
        }
        return transactions.execute(status -> operation.get());
    }

    private static TransactionTemplate requiresNewTransactions(PlatformTransactionManager transactionManager) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    private static final class CreationDuplicateException extends RuntimeException {
        private final String creationKey;
        private final DuplicateKeyException duplicateCause;

        private CreationDuplicateException(String creationKey, DuplicateKeyException cause) {
            super(cause);
            this.creationKey = creationKey;
            this.duplicateCause = cause;
        }
    }

    private static final class MessageDuplicateException extends RuntimeException {
        private final Long conversationId;
        private final String idempotencyKey;
        private final DuplicateKeyException duplicateCause;

        private MessageDuplicateException(Long conversationId, String idempotencyKey, DuplicateKeyException cause) {
            super(cause);
            this.conversationId = conversationId;
            this.idempotencyKey = idempotencyKey;
            this.duplicateCause = cause;
        }
    }

    private record DispatchCommand(Long conversationId, Long taskId, String runId, String message) { }
    private record RestoredConversation(ConversationResult result, DispatchCommand dispatch) { }
    private record RestoredRun(RunResult result, DispatchCommand dispatch) { }

    public record CreateCommand(String message, Long resumeId, String jobDescription, String jobDescriptionName,
            Long jobResearchTaskId, String idempotencyKey) {
        public CreateCommand(String message, Long resumeId, String jobDescription, String jobDescriptionName,
                String idempotencyKey) {
            this(message, resumeId, jobDescription, jobDescriptionName, null, idempotencyKey);
        }
        public CreateCommand(String message, Long resumeId, String idempotencyKey) {
            this(message, resumeId, null, null, null, idempotencyKey);
        }
    }
    public record SendCommand(String message, Long resumeId, String jobDescription, String jobDescriptionName,
            Long jobResearchTaskId, String idempotencyKey) {
        public SendCommand(String message, Long resumeId, String jobDescription, String jobDescriptionName,
                String idempotencyKey) {
            this(message, resumeId, jobDescription, jobDescriptionName, null, idempotencyKey);
        }
        public SendCommand(String message, String idempotencyKey) {
            this(message, null, null, null, null, idempotencyKey);
        }
    }
    public record ConversationResult(Long sessionId, String status, String targetRole, String city, Long resumeId,
            String runId, Long jobResearchTaskId, Long messageId) {
        public ConversationResult(Long sessionId, String status, String targetRole, String city, Long resumeId,
                String runId, Long jobResearchTaskId) {
            this(sessionId, status, targetRole, city, resumeId, runId, jobResearchTaskId, null);
        }
    }
    public record RunResult(String runId, Long jobResearchTaskId, Long messageId) {
        public RunResult(String runId, Long jobResearchTaskId) {
            this(runId, jobResearchTaskId, null);
        }
    }
    public record ConversationSummary(Long id, String title, String status, LocalDateTime createdAt) { }
    public record ConversationPage(List<ConversationSummary> items, String nextCursor, boolean hasMore) { }
}
