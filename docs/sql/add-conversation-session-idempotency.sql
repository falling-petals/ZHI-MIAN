-- Execute after docs/sql/add-conversation-message-job-task.sql.
-- Adds durable, user-scoped idempotency for conversation creation.
-- Flyway is disabled; execute this manual upgrade once in the documented order.

ALTER TABLE conversation_session
    ADD COLUMN creation_idempotency_key VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL AFTER current_run_id,
    ADD UNIQUE KEY uk_conversation_session_creation_idempotency
        (user_id, creation_idempotency_key);
