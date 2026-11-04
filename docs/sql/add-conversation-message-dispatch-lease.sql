-- Execute after docs/sql/add-conversation-session-idempotency.sql.
-- Persists recoverable dispatch state for job-backed conversation messages.
-- Flyway is disabled; execute this manual upgrade once in the documented order.

ALTER TABLE conversation_message
    ADD COLUMN dispatch_status VARCHAR(16) NULL AFTER job_research_task_id,
    ADD COLUMN dispatch_lease_until DATETIME(6) NULL AFTER dispatch_status,
    ADD KEY idx_conversation_message_dispatch
        (conversation_id, run_id, dispatch_status, dispatch_lease_until),
    ADD CONSTRAINT chk_conversation_message_dispatch_status
        CHECK (dispatch_status IS NULL OR dispatch_status IN ('PENDING', 'LEASED', 'COMPLETED', 'CANCELLED'));

UPDATE conversation_message cm
SET dispatch_status = CASE
    WHEN EXISTS (
        SELECT 1
        FROM agent_run_event are
        WHERE are.conversation_id = cm.conversation_id
          AND are.run_id = cm.run_id
          AND are.type = 'DONE'
    ) THEN 'COMPLETED'
    ELSE 'PENDING'
END
WHERE cm.job_research_task_id IS NOT NULL
  AND cm.dispatch_status IS NULL;
