package com.qtech.zhimian.conversation.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Starts a committed run and records startup failures outside the originating message transaction. */
@Service
public class ConversationRunDispatcher {
    private static final Logger log = LoggerFactory.getLogger(ConversationRunDispatcher.class);
    private final AgentRunService agentRunService;
    private final ConversationDispatchLeaseService leaseService;

    public ConversationRunDispatcher(AgentRunService agentRunService) {
        this(agentRunService, null);
    }

    @Autowired
    public ConversationRunDispatcher(AgentRunService agentRunService, ConversationDispatchLeaseService leaseService) {
        this.agentRunService = agentRunService;
        this.leaseService = leaseService;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = DispatchRejectedException.class)
    public void dispatch(Long conversationId, Long taskId, String runId, String message) {
        if (leaseService == null) {
            dispatchWithoutLease(conversationId, taskId, runId, message);
            return;
        }
        String leaseToken = leaseService.claim(conversationId, runId);
        if (leaseToken == null) {
            return;
        }
        try {
            agentRunService.run(conversationId, taskId, runId, message, leaseToken);
        } catch (RuntimeException exception) {
            if (!leaseService.releaseAndRestoreSession(conversationId, runId, leaseToken)) {
                log.warn("Rejected dispatch no longer owns its lease conversationId={} runId={}", conversationId,
                        runId);
            }
            log.warn("Conversation run dispatch was rejected and remains recoverable conversationId={} runId={}",
                    conversationId, runId, exception);
            throw new DispatchRejectedException(exception);
        }
    }

    private void dispatchWithoutLease(Long conversationId, Long taskId, String runId, String message) {
        agentRunService.run(conversationId, taskId, runId, message);
    }

    static final class DispatchRejectedException extends RuntimeException {
        private DispatchRejectedException(RuntimeException cause) {
            super("Conversation run dispatch was rejected", cause);
        }
    }
}
