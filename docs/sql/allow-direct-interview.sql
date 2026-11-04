-- Execute after docs/sql/add-interview-conversation-source.sql.
-- Flyway is disabled; execute this file manually after the preceding scripts.

ALTER TABLE interview_session
    DROP FOREIGN KEY fk_interview_session_task,
    DROP CHECK chk_interview_session_candidate_source;

ALTER TABLE interview_session
    MODIFY COLUMN job_research_task_id BIGINT UNSIGNED NULL,
    ADD CONSTRAINT fk_interview_session_task
        FOREIGN KEY (job_research_task_id) REFERENCES job_research_task (id),
    ADD CONSTRAINT chk_interview_session_candidate_source
        CHECK (resume_id IS NOT NULL OR conversation_id IS NOT NULL);
