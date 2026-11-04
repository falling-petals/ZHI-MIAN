-- Execute after docs/sql/add-conversation-message-idempotency.sql.
-- Stores the job-research task selected by an idempotent conversation message.
-- Flyway is disabled; execute this manual upgrade once in the documented order.

ALTER TABLE conversation_message
    ADD COLUMN job_research_task_id BIGINT UNSIGNED NULL AFTER idempotency_key,
    ADD KEY idx_conversation_message_job_task (job_research_task_id),
    ADD CONSTRAINT fk_conversation_message_job_task
        FOREIGN KEY (job_research_task_id) REFERENCES job_research_task (id);
