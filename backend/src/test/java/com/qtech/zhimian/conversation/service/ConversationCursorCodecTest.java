package com.qtech.zhimian.conversation.service;

import com.qtech.zhimian.common.exception.BusinessException;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationCursorCodecTest {

    private final ConversationCursorCodec codec = new ConversationCursorCodec();

    @Test
    void roundTripsCreatedAtAndId() {
        LocalDateTime createdAt = LocalDateTime.of(2026, 8, 7, 12, 30, 45, 123_000_000);

        ConversationCursorCodec.Cursor cursor = codec.decode(codec.encode(createdAt, 42L));

        assertThat(cursor.createdAt()).isEqualTo(createdAt);
        assertThat(cursor.id()).isEqualTo(42L);
    }

    @Test
    void rejectsMalformedAndNonPositiveCursors() {
        assertThatThrownBy(() -> codec.decode("not-base64"))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo("CONVERSATION_CURSOR_INVALID"));
        String nonPositive = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("2026-08-07T12:00\n0".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(() -> codec.decode(nonPositive))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo("CONVERSATION_CURSOR_INVALID"));
    }
}
