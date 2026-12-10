-- Run once against the SCM MySQL database before deploying the REST code.
-- Existing and standalone tasks remain unlinked (PROJECT_ID IS NULL).
ALTER TABLE DaywiseTask
    ADD COLUMN PROJECT_ID INT NULL,
    ADD INDEX IDX_DAYWISE_TASK_PROJECT_ID (PROJECT_ID);
