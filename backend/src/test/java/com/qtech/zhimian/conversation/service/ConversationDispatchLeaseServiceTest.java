package com.qtech.zhimian.conversation.service;

import com.qtech.zhimian.conversation.mapper.ConversationMessageMapper;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import java.time.Duration;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ConversationDispatchLeaseServiceTest {

    private static final long LEASE_DURATION_MICROS = Duration.ofMinutes(5).toNanos() / 1_000L;

    @Test
    void claimUsesAnAtomicPendingOrExpiredLeaseUpdate() {
        ConversationMessageMapper messages = mock(ConversationMessageMapper.class);
        given(messages.claimDispatchLease(org.mockito.ArgumentMatchers.eq(101L),
                org.mockito.ArgumentMatchers.eq("run-stable"), anyString(),
                org.mockito.ArgumentMatchers.eq(LEASE_DURATION_MICROS)))
                .willReturn(1, 0);
        ConversationDispatchLeaseService leases = new ConversationDispatchLeaseService(messages,
                mock(ConversationSessionMapper.class),
                Duration.ofMinutes(5), Duration.ofMinutes(1));

        assertThat(leases.claim(101L, "run-stable")).isNotBlank();
        assertThat(leases.claim(101L, "run-stable")).isNull();
    }

    @Test
    void staleOwnerCannotRenewCompleteOrReleaseANewerOwnersLease() {
        ConversationMessageMapper messages = mock(ConversationMessageMapper.class);
        given(messages.renewDispatchLease(101L, "run-stable", "owner-a",
                LEASE_DURATION_MICROS)).willReturn(0);
        given(messages.completeDispatch(101L, "run-stable", "owner-a")).willReturn(0);
        given(messages.releaseDispatchLease(101L, "run-stable", "owner-a")).willReturn(0);
        given(messages.renewDispatchLease(101L, "run-stable", "owner-b",
                LEASE_DURATION_MICROS)).willReturn(1);
        ConversationDispatchLeaseService leases = new ConversationDispatchLeaseService(messages,
                mock(ConversationSessionMapper.class),
                Duration.ofMinutes(5), Duration.ofMinutes(1));

        assertThat(leases.renew(101L, "run-stable", "owner-a")).isFalse();
        assertThat(leases.complete(101L, "run-stable", "owner-a")).isFalse();
        assertThat(leases.release(101L, "run-stable", "owner-a")).isFalse();
        assertThat(leases.renew(101L, "run-stable", "owner-b")).isTrue();
    }

    @Test
    void expiredOwnerCannotRenewCompleteOrReleaseBeforeAnotherOwnerClaims() {
        ConversationMessageMapper messages = mock(ConversationMessageMapper.class);
        given(messages.renewDispatchLease(101L, "run-stable", "expired-owner",
                LEASE_DURATION_MICROS)).willReturn(0);
        given(messages.completeDispatch(101L, "run-stable", "expired-owner")).willReturn(0);
        given(messages.releaseDispatchLease(101L, "run-stable", "expired-owner")).willReturn(0);
        ConversationDispatchLeaseService leases = new ConversationDispatchLeaseService(messages,
                mock(ConversationSessionMapper.class),
                Duration.ofMinutes(5), Duration.ofMinutes(1));

        assertThat(leases.renew(101L, "run-stable", "expired-owner")).isFalse();
        assertThat(leases.complete(101L, "run-stable", "expired-owner")).isFalse();
        assertThat(leases.release(101L, "run-stable", "expired-owner")).isFalse();
    }

    @Test
    void heartbeatMustBeShorterThanTheLeaseDuration() {
        ConversationMessageMapper messages = mock(ConversationMessageMapper.class);

        assertThatThrownBy(() -> new ConversationDispatchLeaseService(messages,
                mock(ConversationSessionMapper.class),
                Duration.ofMinutes(5), Duration.ofMinutes(5)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("heartbeatInterval");
    }

    @Test
    void failedReleaseDoesNotRestoreTheSession() {
        ConversationMessageMapper messages = mock(ConversationMessageMapper.class);
        ConversationSessionMapper sessions = mock(ConversationSessionMapper.class);
        given(messages.releaseDispatchLease(101L, "run-stable", "stale-owner")).willReturn(0);
        ConversationDispatchLeaseService leases = new ConversationDispatchLeaseService(messages, sessions,
                Duration.ofMinutes(5), Duration.ofMinutes(1));

        assertThat(leases.releaseAndRestoreSession(101L, "run-stable", "stale-owner")).isFalse();

        verify(sessions, never()).markActiveIfCurrent(any(), any());
    }
}
