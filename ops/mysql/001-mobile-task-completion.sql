CREATE TABLE mobile_task_completion (
    task_id INT NOT NULL PRIMARY KEY,
    company_name VARCHAR(500) NOT NULL,
    assignee_id INT NOT NULL,
    lead_id INT NOT NULL,
    manager_id INT,
    assigner_id INT,
    admin_escalated_at VARCHAR(35),
    stage VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    revision BIGINT NOT NULL DEFAULT 0,
    attempt BIGINT NOT NULL DEFAULT 0,
    manager_required BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT fk_completion_task FOREIGN KEY (task_id) REFERENCES DaywiseTask (SR_NO),
    CONSTRAINT ck_completion_reviewers CHECK (
        assignee_id > 0 AND lead_id > 0 AND lead_id <> assignee_id
        AND (manager_id IS NULL OR (manager_id > 0 AND manager_id <> assignee_id AND manager_id <> lead_id))
    ),
    CONSTRAINT ck_completion_stage CHECK (stage IN ('OPEN', 'LEAD_REVIEW', 'MANAGER_REVIEW', 'COMPLETED', 'CHANGES_REQUESTED'))
) ENGINE=InnoDB;

CREATE INDEX ix_completion_lead ON mobile_task_completion (lead_id, stage, task_id);
CREATE INDEX ix_completion_manager ON mobile_task_completion (manager_id, stage, task_id);

CREATE TABLE mobile_task_completion_event (
    task_id INT NOT NULL,
    revision BIGINT NOT NULL,
    attempt BIGINT NOT NULL,
    actor_id INT NOT NULL,
    actor_name VARCHAR(500) NOT NULL,
    action VARCHAR(10) NOT NULL,
    event_kind VARCHAR(20) NOT NULL,
    event_at VARCHAR(35) NOT NULL,
    note VARCHAR(255) NOT NULL,
    request_key VARCHAR(128) NOT NULL,
    prior_stage VARCHAR(20) NOT NULL,
    result_stage VARCHAR(20) NOT NULL,
    manager_required BOOLEAN NOT NULL,
    PRIMARY KEY (task_id, revision),
    CONSTRAINT fk_completion_event_task FOREIGN KEY (task_id) REFERENCES mobile_task_completion (task_id),
    CONSTRAINT uq_completion_request UNIQUE (task_id, actor_id, request_key)
) ENGINE=InnoDB;

CREATE INDEX ix_completion_attempt ON mobile_task_completion_event (task_id, attempt, revision);
