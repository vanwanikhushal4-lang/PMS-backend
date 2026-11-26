-- Apply after schema.sql, before deploying the mobile login history routes.
CREATE TABLE scm_mobile_login_event (
    EVENT_ID INT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    LOGIN_ID INT NOT NULL,
    COMPANY_CODE VARCHAR(48) NOT NULL,
    SIGNED_IN_AT BIGINT NOT NULL,
    EVENT_SOURCE VARCHAR(12) NOT NULL,
    FOREIGN KEY (LOGIN_ID) REFERENCES scm_mobile_account (LOGIN_ID) ON DELETE CASCADE
);

CREATE INDEX scm_mobile_login_event_scope ON scm_mobile_login_event (COMPANY_CODE, LOGIN_ID, EVENT_ID);
