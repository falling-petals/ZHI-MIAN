-- Execute after docs/sql/add-conversation-message-dispatch-lease-token.sql.
-- Flyway is disabled; execute this file manually after the preceding scripts.

ALTER TABLE interview_session
    MODIFY COLUMN resume_id BIGINT UNSIGNED NULL,
    ADD COLUMN conversation_id BIGINT UNSIGNED NULL AFTER resume_id,
    ADD KEY idx_interview_session_conversation_id (conversation_id),
    ADD CONSTRAINT fk_interview_session_conversation
        FOREIGN KEY (conversation_id) REFERENCES conversation_session (id),
    ADD CONSTRAINT chk_interview_session_candidate_source
        CHECK (resume_id IS NOT NULL OR conversation_id IS NOT NULL);
