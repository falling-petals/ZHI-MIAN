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
