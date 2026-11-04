CREATE TABLE `user` (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    username VARCHAR(32) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE resume (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    title VARCHAR(200) NOT NULL,
    version_no INT UNSIGNED NOT NULL,
    raw_text MEDIUMTEXT NOT NULL,
    target_role VARCHAR(200) NULL,
    target_city VARCHAR(100) NULL,
    structured_data JSON NULL,
    deleted_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_resume_user_version (user_id, version_no),
    KEY idx_resume_user_active (user_id, deleted_at, created_at),
    CONSTRAINT fk_resume_user FOREIGN KEY (user_id) REFERENCES `user` (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE job_research_task (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    role VARCHAR(200) NOT NULL,
    city VARCHAR(100) NOT NULL,
    keywords VARCHAR(500) NOT NULL DEFAULT '',
    status VARCHAR(32) NOT NULL,
    sample_count INT UNSIGNED NOT NULL DEFAULT 0,
    failure_reason VARCHAR(1000) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_job_research_task_user_id (user_id),
    CONSTRAINT chk_job_research_task_status CHECK (
        status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'INSUFFICIENT_SAMPLES')
    ),
    CONSTRAINT fk_job_research_task_user FOREIGN KEY (user_id) REFERENCES `user` (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE job_posting (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    task_id BIGINT UNSIGNED NOT NULL,
    title VARCHAR(300) NOT NULL,
    company VARCHAR(300) NULL,
    source_name VARCHAR(100) NULL,
    source_url VARCHAR(765) NOT NULL,
    published_at DATETIME(6) NULL,
    captured_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    job_description MEDIUMTEXT NOT NULL,
    requirement_data JSON NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_job_posting_task_source_url (task_id, source_url),
    CONSTRAINT fk_job_posting_task FOREIGN KEY (task_id) REFERENCES job_research_task (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE job_market_summary (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    task_id BIGINT UNSIGNED NOT NULL,
    summary_data JSON NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_job_market_summary_task_id (task_id),
    CONSTRAINT fk_job_market_summary_task FOREIGN KEY (task_id) REFERENCES job_research_task (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE job_research_log (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    task_id BIGINT UNSIGNED NOT NULL,
    step_name VARCHAR(100) NOT NULL,
    input_summary VARCHAR(1000) NULL,
    output_summary VARCHAR(1000) NULL,
    status VARCHAR(32) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_job_research_log_task_created_at (task_id, created_at),
    CONSTRAINT fk_job_research_log_task FOREIGN KEY (task_id) REFERENCES job_research_task (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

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
    creation_idempotency_key VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_conversation_session_creation_idempotency (user_id, creation_idempotency_key),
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
    idempotency_key VARCHAR(100) NULL,
    job_research_task_id BIGINT UNSIGNED NULL,
    dispatch_status VARCHAR(16) NULL,
    dispatch_lease_token VARCHAR(36) NULL,
    dispatch_lease_until DATETIME(6) NULL,
    `timestamp` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_conversation_message_sequence (conversation_id, message_sequence),
    UNIQUE KEY uk_conversation_message_idempotency (conversation_id, idempotency_key),
    KEY idx_conversation_message_job_task (job_research_task_id),
    KEY idx_conversation_message_dispatch
        (conversation_id, run_id, dispatch_status, dispatch_lease_until),
    CONSTRAINT chk_conversation_message_dispatch_status
        CHECK (dispatch_status IS NULL OR dispatch_status IN
            ('PENDING', 'LEASED', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT fk_conversation_message_conversation
        FOREIGN KEY (conversation_id) REFERENCES conversation_session (id),
    CONSTRAINT fk_conversation_message_job_task
        FOREIGN KEY (job_research_task_id) REFERENCES job_research_task (id)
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

CREATE TABLE resume_analysis (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    resume_id BIGINT UNSIGNED NOT NULL,
    job_research_task_id BIGINT UNSIGNED NULL,
    analysis_data JSON NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_resume_analysis_user_id (user_id),
    KEY idx_resume_analysis_resume_id (resume_id),
    KEY idx_resume_analysis_task_id (job_research_task_id),
    CONSTRAINT fk_resume_analysis_user FOREIGN KEY (user_id) REFERENCES `user` (id),
    CONSTRAINT fk_resume_analysis_resume FOREIGN KEY (resume_id) REFERENCES resume (id),
    CONSTRAINT fk_resume_analysis_task FOREIGN KEY (job_research_task_id) REFERENCES job_research_task (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE interview_session (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    resume_id BIGINT UNSIGNED NULL,
    conversation_id BIGINT UNSIGNED NULL,
    job_research_task_id BIGINT UNSIGNED NULL,
    status VARCHAR(32) NOT NULL,
    report_data JSON NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_interview_session_user_id (user_id),
    KEY idx_interview_session_resume_id (resume_id),
    KEY idx_interview_session_conversation_id (conversation_id),
    KEY idx_interview_session_task_id (job_research_task_id),
    CONSTRAINT chk_interview_session_candidate_source
        CHECK (resume_id IS NOT NULL OR conversation_id IS NOT NULL),
    CONSTRAINT fk_interview_session_user FOREIGN KEY (user_id) REFERENCES `user` (id),
    CONSTRAINT fk_interview_session_resume FOREIGN KEY (resume_id) REFERENCES resume (id),
    CONSTRAINT fk_interview_session_conversation
        FOREIGN KEY (conversation_id) REFERENCES conversation_session (id),
    CONSTRAINT fk_interview_session_task
        FOREIGN KEY (job_research_task_id) REFERENCES job_research_task (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE interview_turn (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    session_id BIGINT UNSIGNED NOT NULL,
    turn_no INT UNSIGNED NOT NULL,
    question_text TEXT NOT NULL,
    answer_text TEXT NULL,
    is_follow_up BOOLEAN NOT NULL DEFAULT FALSE,
    evaluation_data JSON NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_interview_turn_session_turn_no (session_id, turn_no),
    CONSTRAINT fk_interview_turn_session FOREIGN KEY (session_id) REFERENCES interview_session (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
