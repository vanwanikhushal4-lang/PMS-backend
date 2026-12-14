DELIMITER $$

CREATE TRIGGER mobile_task_completion_guard
BEFORE UPDATE ON DaywiseTask
FOR EACH ROW
BEGIN
    DECLARE review_stage VARCHAR(20) DEFAULT NULL;
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET review_stage = NULL;

    SELECT stage INTO review_stage
      FROM mobile_task_completion
     WHERE task_id = OLD.SR_NO
       FOR UPDATE;

    IF review_stage IS NOT NULL THEN
        IF NOT (NEW.DEVELOPER_NAME <=> OLD.DEVELOPER_NAME)
            OR NOT (NEW.TEAM_LEADER <=> OLD.TEAM_LEADER)
            OR NOT (NEW.MANAGER_NAME <=> OLD.MANAGER_NAME)
            OR NOT (NEW.ASSIGNBY <=> OLD.ASSIGNBY) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Completion enrollment must be reconciled before reassignment';
        END IF;

        IF BINARY COALESCE(NEW.STATUS, '') <> BINARY COALESCE(OLD.STATUS, '')
            AND ((review_stage <> 'COMPLETED'
                  AND LOWER(TRIM(COALESCE(NEW.STATUS, ''))) IN ('completed', 'closed', 'cancelled', 'canceled'))
                 OR (review_stage = 'COMPLETED' AND LOWER(TRIM(COALESCE(NEW.STATUS, ''))) <> 'completed')) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Use the completion approval workflow for this task';
        END IF;
    END IF;
END$$

DELIMITER ;
