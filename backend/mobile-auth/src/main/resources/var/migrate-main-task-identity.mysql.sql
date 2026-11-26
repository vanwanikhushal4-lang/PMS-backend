-- Apply in staging before deploying the matching JSP and mobile Main Task writers.
-- Preserve the existing signed integer primary key and all legacy row IDs.
ALTER TABLE MainTaskDetails MODIFY COLUMN SR_NO INT NOT NULL AUTO_INCREMENT;
