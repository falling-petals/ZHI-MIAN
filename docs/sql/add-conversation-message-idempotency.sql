-- Execute after docs/sql/add-conversation-chat.sql.
-- Adds durable message idempotency to an existing conversation_message table; Flyway is disabled.

ALTER TABLE conversation_message
    ADD COLUMN idempotency_key VARCHAR(100) NULL AFTER run_id,
    ADD UNIQUE KEY uk_conversation_message_idempotency (conversation_id, idempotency_key);
