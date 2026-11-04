package com.qtech.zhimian.conversation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.conversation.agent.AgentEventPublisher;
import com.qtech.zhimian.conversation.entity.ConversationMessage;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.AgentRunEventMapper;
import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import com.qtech.zhimian.conversation.web.AgentEvent;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class ConversationCommandService {
    private final ConversationSessionMapper sessionMapper;
    private final ConversationMessageMapper messageMapper;
    private final AgentRunEventMapper eventMapper;
    private final ConversationRunDispatcher dispatcher;
    private final AgentEventPublisher publisher;
    private final TemporaryProfileService temporaryProfileService;

    public ConversationCommandService(ConversationSessionMapper sessionMapper, ConversationMessageMapper messageMapper,
            AgentRunEventMapper eventMapper, ConversationRunDispatcher dispatcher, AgentEventPublisher publisher) {
        this(sessionMapper, messageMapper, eventMapper, dispatcher, publisher,
                new TemporaryProfileService(new ObjectMapper()));
    }

    @Autowired
    public ConversationCommandService(ConversationSessionMapper sessionMapper, ConversationMessageMapper messageMapper,
            AgentRunEventMapper eventMapper, ConversationRunDispatcher dispatcher, AgentEventPublisher publisher,
            TemporaryProfileService temporaryProfileService) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.eventMapper = eventMapper;
        this.dispatcher = dispatcher;
        this.publisher = publisher;
        this.temporaryProfileService = temporaryProfileService;
    }

    @Transactional
    public void cancel(Long userId, Long conversationId, String runId) {
        requireOwnedSession(userId, conversationId);
        if (messageMapper.cancelDispatch(conversationId, runId) != 1) {
            throw new BusinessException("RUN_NOT_ACTIVE", "This response has already finished");
        }
        sessionMapper.markActiveIfCurrent(conversationId, runId);
        afterCommit(() -> publisher.publish(conversationId,
                AgentEvent.done(runId, 0, "cancelled", "已停止生成", "已保留停止前的回答。",
                        Map.of("cancelled", true), Instant.now())));
    }

    @Transactional
    public ConversationOrchestrator.RunResult editLatest(Long userId, Long conversationId, Long messageId,
            String content, String idempotencyKey) {
        ConversationSession session = requireOwnedSession(userId, conversationId);
        ConversationMessage latest = messageMapper.selectLatestUserMessageForUpdate(conversationId);
        if (latest == null || !messageId.equals(latest.getId())) {
            throw new BusinessException("MESSAGE_NOT_EDITABLE", "Only the latest message can be edited");
        }

        String oldRunId = latest.getRunId();
        if (oldRunId != null) {
            messageMapper.cancelForReplacement(conversationId, oldRunId);
            eventMapper.deleteByConversationIdAndRunId(conversationId, oldRunId);
        }
        String runId = "run-" + UUID.randomUUID();
        String commandKey = normalizeIdempotencyKey(idempotencyKey);
        if (messageMapper.replaceForEdit(conversationId, messageId, content, runId, commandKey) != 1) {
            throw new BusinessException("MESSAGE_NOT_EDITABLE", "Only the latest message can be edited");
        }
        temporaryProfileService.rebuild(session, messageMapper.selectByConversationIdOrdered(conversationId));
        sessionMapper.updateTemporaryProfile(conversationId, session.getTargetRole(), session.getCity(),
                session.getTemporaryProfileJson());
        sessionMapper.startRun(conversationId, runId);
        afterCommit(() -> dispatcher.dispatch(conversationId, null, runId, content));
        return new ConversationOrchestrator.RunResult(runId, null, messageId);
    }

    private ConversationSession requireOwnedSession(Long userId, Long conversationId) {
        if (sessionMapper.lockById(conversationId) == null) {
            throw new BusinessException("CONVERSATION_NOT_FOUND", "Conversation does not exist");
        }
        ConversationSession session = sessionMapper.selectById(conversationId);
        if (session == null || !userId.equals(session.getUserId())) {
            throw new BusinessException("CONVERSATION_NOT_FOUND", "Conversation does not exist");
        }
        return session;
    }

    private String normalizeIdempotencyKey(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.strip();
        return normalized.isEmpty() ? null : normalized;
    }

    private void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
