ALTER TABLE resume
    ADD COLUMN deleted_at DATETIME(6) NULL AFTER structured_data;

CREATE INDEX idx_resume_user_active
    ON resume (user_id, deleted_at, created_at);
