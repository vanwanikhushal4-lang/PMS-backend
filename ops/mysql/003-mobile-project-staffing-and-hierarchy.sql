-- Run after 20261210_add_mobile_project_api_state.sql.
-- Adds optimistic locking revision and create-idempotency metadata to MOBILE_PROJECT_API_STATE,
-- and adds mobile_project_staffing_event for audited, idempotent Team Lead staffing updates.

ALTER TABLE MOBILE_PROJECT_API_STATE ADD COLUMN ACTOR_LOGINID INT NULL;
ALTER TABLE MOBILE_PROJECT_API_STATE ADD COLUMN IDEMPOTENCY_KEY VARCHAR(128) NULL;
ALTER TABLE MOBILE_PROJECT_API_STATE ADD COLUMN PAYLOAD_HASH CHAR(64) NULL;
ALTER TABLE MOBILE_PROJECT_API_STATE ADD COLUMN REVISION BIGINT NOT NULL DEFAULT 1;

ALTER TABLE MOBILE_PROJECT_API_STATE
    ADD CONSTRAINT UK_MOBILE_PROJECT_IDEMPOTENCY UNIQUE (COMPANY, ACTOR_LOGINID, IDEMPOTENCY_KEY);

CREATE TABLE IF NOT EXISTS mobile_project_staffing_event (
    project_sr_no INT NOT NULL,
    revision BIGINT NOT NULL,
    company VARCHAR(191) NOT NULL,
    actor_loginid INT NOT NULL,
    project_manager_loginid INT NOT NULL,
    previous_team_lead_loginid INT NULL,
    team_lead_loginid INT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    payload_hash CHAR(64) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (project_sr_no, revision),
    CONSTRAINT fk_project_staffing_project FOREIGN KEY (project_sr_no) REFERENCES MOBILE_PROJECT_API_STATE (PROJECT_SR_NO),
    CONSTRAINT uk_project_staffing_request UNIQUE (project_sr_no, company, actor_loginid, idempotency_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX ix_project_staffing_company ON mobile_project_staffing_event (company, project_sr_no, created_at);
