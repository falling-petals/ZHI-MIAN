package com.qtech.zhimian.conversation.service;

import com.qtech.zhimian.common.exception.BusinessException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Base64;

public final class ConversationCursorCodec {
    private static final int MAX_CURSOR_LENGTH = 1024;

    public String encode(LocalDateTime createdAt, Long id) {
        if (createdAt == null || id == null || id <= 0) {
            throw invalidCursor();
        }
        String value = createdAt + "\n" + id;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    public Cursor decode(String value) {
        if (value == null || value.isBlank() || value.length() > MAX_CURSOR_LENGTH) {
            throw invalidCursor();
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
            String[] fields = decoded.split("\\n", -1);
            if (fields.length != 2 || fields[0].isBlank() || fields[1].isBlank()) {
                throw invalidCursor();
            }
            LocalDateTime createdAt = LocalDateTime.parse(fields[0]);
            long id = Long.parseLong(fields[1]);
            if (id <= 0) {
                throw invalidCursor();
            }
            return new Cursor(createdAt, id);
        } catch (IllegalArgumentException | DateTimeParseException exception) {
            if (exception instanceof BusinessException businessException) {
                throw businessException;
            }
            throw invalidCursor();
        }
    }

    private BusinessException invalidCursor() {
        return new BusinessException("CONVERSATION_CURSOR_INVALID", "会话游标无效，请重新加载");
    }

    public record Cursor(LocalDateTime createdAt, Long id) { }
}
