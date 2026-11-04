package com.qtech.zhimian.conversation.service;

import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Coordinates at-least-once delivery for a stable run id, not exactly-once execution. The lease fences dispatch
 * owners, but agent tools and persistence side effects must use the stable run id as their idempotency boundary
 * because work already in progress cannot always be interrupted safely.
 */
@Service
public class ConversationDispatchLeaseService {
    private final ConversationMessageMapper messageMapper;
    private final ConversationSessionMapper sessionMapper;
    private final long leaseDurationMicros;
    private final Duration heartbeatInterval;

    @Autowired
    public ConversationDispatchLeaseService(ConversationMessageMapper messageMapper,
            ConversationSessionMapper sessionMapper,
            @Value("${zhimian.agent.dispatch-lease-duration:PT5M}") Duration leaseDuration,
            @Value("${zhimian.agent.dispatch-heartbeat-interval:PT1M}") Duration heartbeatInterval) {
        if (leaseDuration.isZero() || leaseDuration.isNegative()) {
            throw new IllegalArgumentException("leaseDuration must be positive");
        }
        if (heartbeatInterval.isZero() || heartbeatInterval.isNegative()
                || heartbeatInterval.compareTo(leaseDuration) >= 0) {
            throw new IllegalArgumentException("heartbeatInterval must be positive and shorter than leaseDuration");
        }
        this.messageMapper = messageMapper;
        this.sessionMapper = sessionMapper;
        this.leaseDurationMicros = leaseDuration.toNanos() / 1_000L;
        if (leaseDurationMicros == 0) {
            throw new IllegalArgumentException("leaseDuration must be at least one microsecond");
        }
        this.heartbeatInterval = heartbeatInterval;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String claim(Long conversationId, String runId) {
        String leaseToken = UUID.randomUUID().toString();
        return messageMapper.claimDispatchLease(conversationId, runId, leaseToken,
                leaseDurationMicros) == 1 ? leaseToken : null;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean renew(Long conversationId, String runId, String leaseToken) {
        return messageMapper.renewDispatchLease(conversationId, runId, leaseToken, leaseDurationMicros) == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean complete(Long conversationId, String runId, String leaseToken) {
        return messageMapper.completeDispatch(conversationId, runId, leaseToken) == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean release(Long conversationId, String runId, String leaseToken) {
        return messageMapper.releaseDispatchLease(conversationId, runId, leaseToken) == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean releaseAndRestoreSession(Long conversationId, String runId, String leaseToken) {
        if (messageMapper.releaseDispatchLease(conversationId, runId, leaseToken) != 1) {
            return false;
        }
        sessionMapper.markActiveIfCurrent(conversationId, runId);
        return true;
    }

    Duration heartbeatInterval() {
        return heartbeatInterval;
    }
}
