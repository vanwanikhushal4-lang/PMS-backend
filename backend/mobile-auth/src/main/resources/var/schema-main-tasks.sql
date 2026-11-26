-- MainTaskDetails.SR_NO identifies a main task independently of DaywiseTask.
-- Provision links only from reviewed project and company relationships.
CREATE TABLE scm_mobile_project_main_task (
    MAIN_TASK_ID INT NOT NULL PRIMARY KEY,
    PROJECT_ID INT NOT NULL,
    COMPANY_CODE VARCHAR(48) NOT NULL
);
CREATE INDEX scm_mobile_project_main_task_scope ON scm_mobile_project_main_task (PROJECT_ID, COMPANY_CODE, MAIN_TASK_ID);

-- Confirm these exact participants in the company before exposing a legacy roster entry.
CREATE TABLE scm_mobile_main_task_roster (
    PROJECT_ID INT NOT NULL,
    COMPANY_CODE VARCHAR(48) NOT NULL,
    ASSIGNEE_LOGIN_ID INT NOT NULL,
    LEAD_LOGIN_ID INT NOT NULL,
    MANAGER_LOGIN_ID INT NOT NULL,
    PRIMARY KEY (PROJECT_ID, COMPANY_CODE, ASSIGNEE_LOGIN_ID, LEAD_LOGIN_ID, MANAGER_LOGIN_ID)
);

CREATE TABLE scm_mobile_main_task_submission (
    LOGIN_ID INT NOT NULL,
    COMPANY_CODE VARCHAR(48) NOT NULL,
    REQUEST_KEY VARBINARY(64) NOT NULL,
    REQUEST_HASH VARCHAR(43) NOT NULL,
    MAIN_TASK_ID INT NOT NULL,
    PRIMARY KEY (LOGIN_ID, COMPANY_CODE, REQUEST_KEY),
    FOREIGN KEY (MAIN_TASK_ID) REFERENCES scm_mobile_project_main_task (MAIN_TASK_ID),
    FOREIGN KEY (LOGIN_ID) REFERENCES scm_mobile_account (LOGIN_ID) ON DELETE CASCADE
);
