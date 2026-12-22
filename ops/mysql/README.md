# Mobile task completion approval

The workflow is disabled by default. On approved staging MySQL, verify the exact table casing and InnoDB engine of DaywiseTask. Apply 001-mobile-task-completion.sql before 002-mobile-task-completion-guard.sql. The second script uses MySQL client delimiters and protects enrolled tasks from legacy direct completion and reassignment. Test the trigger with the same MySQL version and web and mobile app accounts used in staging.

Set SCM_MOBILE_TASK_COMPLETION_ENABLED=true for the Spring Boot service after applying both scripts. Enroll an open task by the exact DaywiseTask.SR_NO and its verified company. Lock that task row with SELECT FOR UPDATE before checking its current assignment and inserting the scope in the same transaction. Use the exact LOGINMASTER.LOGINID for the assignee, Team Lead, Reporting Manager if assigned, and assigning employee if assigned. Check each ID against the task record and the same company before inserting a scope. Reviewer IDs must be distinct from one another and from the assignee. Historic closed tasks stay outside enrollment and retain their recorded status.

Record admin_escalated_at only from an authoritative Admin escalation event. Preserve that source timestamp when seeding an escalated staging task. The server snapshots the extra approval requirement when the Developer submits. This change uses a stored escalation marker and does not schedule escalation events.

Exercise an ordinary task and an Admin-escalated task using separate Developer, Team Lead, and Reporting Manager accounts. Verify that intermediate review leaves the underlying task active, that a return preserves earlier audit events, and that final approval writes one SCM completion log and moves the task to Completed. Confirm cross-company denial, stale revision rejection, and reuse of the same receipt with the same Idempotency-Key. Verify the legacy Complete action on an enrolled task and one existing unmanaged task. Preserve the scope and audit tables once tasks are enrolled.

The completion integration tests use H2 by default. To exercise both migrations, including the trigger, run `mvn -Dtest=MobileTaskCompletionTest -Dscm.qa.mysql.port=13306 test` against a disposable loopback MySQL 8 instance. Supply its fixture root password through SCM_QA_MYSQL_PASSWORD. Each test creates and removes its own uniquely named database.

## Project staffing and hierarchy state

Apply `003-mobile-project-staffing-and-hierarchy.sql` after `docs/migrations/20261210_add_mobile_project_api_state.sql` (and alongside `001-mobile-task-completion.sql` / `002-mobile-task-completion-guard.sql`). It adds `REVISION`, `ACTOR_LOGINID`, `IDEMPOTENCY_KEY`, and `PAYLOAD_HASH` to `MOBILE_PROJECT_API_STATE` and creates `mobile_project_staffing_event` for audited, idempotent staffing updates. Use `POST /api/mobile/projects/reconcile-legacy` (`dryRun=true` first) to inventory and backfill open legacy `ProjectData` and `DaywiseTask` rows before enabling hierarchy and overdue escalation features.

## Second-reviewer fallback and audit state

Apply `004-mobile-task-completion-reviewer-fallback.sql` after `001-mobile-task-completion.sql` (and alongside `002-mobile-task-completion-guard.sql` and `003-mobile-project-staffing-and-hierarchy.sql`). It adds `manager_source`, `manager_resolved_at`, and `manager_unresolved_reason` to `mobile_task_completion`, and creates `mobile_task_completion_reviewer_audit` to record every automated fallback, in-place repair, operator designation, and unresolved reason without altering `DaywiseTask` assignee/manager text columns protected by `mobile_task_completion_guard`.

## Overdue push delivery

Apply `005-mobile-task-overdue-push.sql` before deploying the updated backend, after the tables from `docs/migrations/20261210_add_task_overdue_notification_tables.sql` exist. Set `PMS_NOTIFICATIONS_OVERDUE_ENABLED=true` to run the overdue scanner and `PMS_NOTIFICATIONS_PUSH_ENABLED=true` to enqueue and send push alerts. Allow outbound HTTPS to `exp.host`. If Expo push security is enabled, provide `PMS_NOTIFICATIONS_PUSH_EXPO_ACCESS_TOKEN` through the server's secret configuration.

New escalations for eligible open tasks queue one alert per registered device. The scanner uses the task deadline and canonical task assignment or project staffing. The Team Lead stage starts at 24 hours overdue, the Project Manager stage at 48 hours, and the same-company MD stage at 72 hours when a single active MD can be resolved. Existing in-app alerts are kept and no historical alerts are queued for push.

In staging, opt in from a signed iOS build and an Android build, then trigger a new overdue stage for each test account. Check the notification on each device and tap it to open Task alerts. An `ACCEPTED` delivery status means Expo confirmed handoff to APNs or FCM. Actual display depends on the device.
