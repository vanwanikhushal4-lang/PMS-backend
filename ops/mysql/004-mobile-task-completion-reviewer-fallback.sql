-- Run after 001-mobile-task-completion.sql (and alongside 002-mobile-task-completion-guard.sql / 003-mobile-project-staffing-and-hierarchy.sql).
-- Adds persisted second-reviewer resolution metadata to mobile_task_completion and creates
-- mobile_task_completion_reviewer_audit for audited reviewer selections, repairs, and unresolved reasons.

ALTER TABLE mobile_task_completion ADD COLUMN manager_source VARCHAR(40) NULL;
ALTER TABLE mobile_task_completion ADD COLUMN manager_resolved_at VARCHAR(35) NULL;
ALTER TABLE mobile_task_completion ADD COLUMN manager_unresolved_reason VARCHAR(255) NULL;

CREATE TABLE IF NOT EXISTS mobile_task_completion_reviewer_audit (
    id BIGINT NOT NULL AUTO_INCREMENT,
    task_id INT NOT NULL,
    company_name VARCHAR(500) NOT NULL,
    stage VARCHAR(20) NOT NULL,
    revision BIGINT NOT NULL,
    attempt BIGINT NOT NULL,
    previous_manager_id INT NULL,
    selected_manager_id INT NULL,
    decision_source VARCHAR(40) NOT NULL,
    trigger_action VARCHAR(32) NOT NULL,
    actor_id INT NULL,
    reason VARCHAR(255) NULL,
    decided_at VARCHAR(35) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_completion_reviewer_audit_task FOREIGN KEY (task_id) REFERENCES mobile_task_completion (task_id),
    CONSTRAINT ck_completion_reviewer_audit_stage CHECK (stage IN ('OPEN', 'LEAD_REVIEW', 'MANAGER_REVIEW', 'COMPLETED', 'CHANGES_REQUESTED')),
    CONSTRAINT ck_completion_reviewer_audit_selected CHECK (selected_manager_id IS NULL OR selected_manager_id > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX ix_completion_reviewer_audit_task ON mobile_task_completion_reviewer_audit (task_id, id);
CREATE INDEX ix_completion_reviewer_audit_source ON mobile_task_completion_reviewer_audit (decision_source, decided_at);
