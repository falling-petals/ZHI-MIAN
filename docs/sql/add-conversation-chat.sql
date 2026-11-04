-- Manual execution order:
-- docs/sql/init-schema.sql -> docs/sql/add-job-research-log.sql -> docs/sql/add-conversation-chat.sql
-- -> docs/sql/add-conversation-message-idempotency.sql -> docs/sql/add-conversation-message-job-task.sql
-- -> docs/sql/add-conversation-session-idempotency.sql -> docs/sql/add-conversation-message-dispatch-lease.sql
-- -> docs/sql/add-conversation-message-dispatch-lease-token.sql
-- -> docs/sql/add-interview-conversation-source.sql -> docs/sql/add-conversation-cockpit.sql
-- Flyway is disabled; execute this file manually after the preceding scripts.

CREATE TABLE conversation_session (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    title VARCHAR(80) NOT NULL DEFAULT '新对话',
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    target_role VARCHAR(200) NULL,
    city VARCHAR(100) NULL,
    goal VARCHAR(1000) NULL,
    temporary_profile_json JSON NULL,
    resume_id BIGINT UNSIGNED NULL,
    job_research_task_id BIGINT UNSIGNED NULL,
    current_run_id VARCHAR(100) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_conversation_session_user_updated_at (user_id, updated_at),
    CONSTRAINT chk_conversation_session_status
        CHECK (status IN ('ACTIVE', 'RUNNING', 'COMPLETED', 'FAILED')),
    CONSTRAINT fk_conversation_session_user FOREIGN KEY (user_id) REFERENCES `user` (id),
    CONSTRAINT fk_conversation_session_resume FOREIGN KEY (resume_id) REFERENCES resume (id),
    CONSTRAINT fk_conversation_session_job_task
        FOREIGN KEY (job_research_task_id) REFERENCES job_research_task (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE conversation_message (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    conversation_id BIGINT UNSIGNED NOT NULL,
    role VARCHAR(32) NOT NULL,
    content MEDIUMTEXT NOT NULL,
    message_sequence BIGINT UNSIGNED NOT NULL,
    run_id VARCHAR(100) NULL,
    `timestamp` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_conversation_message_sequence (conversation_id, message_sequence),
    CONSTRAINT fk_conversation_message_conversation
        FOREIGN KEY (conversation_id) REFERENCES conversation_session (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE agent_run_event (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    conversation_id BIGINT UNSIGNED NOT NULL,
    run_id VARCHAR(100) NOT NULL,
    sequence_no BIGINT UNSIGNED NOT NULL,
    type VARCHAR(32) NOT NULL,
    stage VARCHAR(100) NULL,
    title VARCHAR(300) NULL,
    summary VARCHAR(1000) NULL,
    tool VARCHAR(100) NULL,
    status VARCHAR(32) NOT NULL,
    payload JSON NULL,
    `timestamp` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_agent_run_event_run_sequence (run_id, sequence_no),
    KEY idx_agent_run_event_conversation_run_sequence (conversation_id, run_id, sequence_no),
    KEY idx_agent_run_event_conversation_timestamp (conversation_id, `timestamp`),
    CONSTRAINT fk_agent_run_event_conversation
        FOREIGN KEY (conversation_id) REFERENCES conversation_session (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
