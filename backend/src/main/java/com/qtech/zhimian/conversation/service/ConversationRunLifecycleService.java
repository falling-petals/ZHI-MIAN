package com.qtech.zhimian.conversation.service;

import com.qtech.zhimian.conversation.agent.AgentEventPublisher;
import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import com.qtech.zhimian.conversation.web.AgentEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Commits terminal run state independently of the worker that executed the agent source. */
@Service
public class ConversationRunLifecycleService {
    private final ConversationSessionMapper sessionMapper;
    private final ConversationMessageMapper messageMapper;
    private final AgentEventPublisher publisher;

    public ConversationRunLifecycleService(ConversationSessionMapper sessionMapper,
            ConversationMessageMapper messageMapper, AgentEventPublisher publisher) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.publisher = publisher;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(Long conversationId, String runId) {
        markActiveIfCurrent(conversationId, runId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(Long conversationId, String runId, String leaseToken) {
        if (leaseToken == null || messageMapper.lockOwnedDispatchLease(conversationId, runId, leaseToken) != null) {
            markActiveIfCurrent(conversationId, runId);
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failUncaught(Long conversationId, String runId) {
        failUncaught(conversationId, runId, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failUncaught(Long conversationId, String runId, String leaseToken) {
        List<AgentEvent> terminalEvents = List.of(
                AgentEvent.error(runId, 0, "conversation", "这次没有回答成功",
                        "智面暂时无法完成这次请求，请稍后再试。",
                        Map.of("errorCode", "AGENT_RUN_FAILED"), Instant.now()),
                AgentEvent.done(runId, 0, "complete", "本轮对话已结束",
                        "你可以直接重新提问。", Map.of("success", false), Instant.now()));
        publishBatch(conversationId, terminalEvents, leaseToken);
        markActiveIfCurrent(conversationId, runId);
    }

    private void publishBatch(Long conversationId, List<AgentEvent> events, String leaseToken) {
        if (leaseToken == null) {
            publisher.publishBatch(conversationId, events);
        } else {
            publisher.publishOwnedBatch(conversationId, events, leaseToken);
        }
    }

    private void markActiveIfCurrent(Long conversationId, String runId) {
        sessionMapper.markActiveIfCurrent(conversationId, runId);
    }
}
