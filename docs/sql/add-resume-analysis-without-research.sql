-- Resume optimization is based on the resume itself; keep the legacy column nullable.
ALTER TABLE resume_analysis
    MODIFY COLUMN job_research_task_id BIGINT UNSIGNED NULL;
