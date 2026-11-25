# PMS Mobile first staging delivery

The Boot application carries the reference mobile adapter from PMS Mobile revision 268bfbb5e242be563107c7747da911f2e92cfb9a. The scm-mobile-auth Spring profile enables the following HTTPS routes.

| Method | Relative path under /mobile/v1/auth/ | Required grant |
| --- | --- | --- |
| POST | sign-in, challenge/verify, challenge/resend | Company credentials and the configured proof |
| GET | session, profile, workspace | Current bearer session |
| POST | sign-out | Current bearer session |
| POST | projects/list, projects/detail | projects.read |
| POST | projects/tasks | projects.read and task access, with the exact project and task grants |
| POST | tasks/assigned-to-me, tasks/assigned-by-me, tasks/completed | Task access for the verified login and company |

The first delivery advertises projects.read, tasks.assigned-by-me and tasks.assigned-to-me according to provisioned grants. Unavailable actions stay hidden in the client. The reference implementation contains additional business logic for later delivery.

## Deploy and seed

1. Build with JDK 11 or 17 and Maven 3.9.9 using the root README. Deploy the commit and its WAR together. Use one application instance because sessions, challenges and request throttles live in the JVM.
2. Apply the first-release SQL scripts once in order to a staging MySQL 8 database containing the legacy SCM schema. Use schema.sql, schema-projects.sql, schema-tasks.sql, and schema-project-workspace.sql. Record the deployed Git commit and these script names in the environment's migration ledger. Other SQL files in this folder accompany subsequent adapter workflows. Managed credentials and a snapshot of the legacy schema come from the deployment owner.
3. Give the mobile JDBC user scoped reads of LOGINMASTER (including profile and company columns, excluding legacy password and secret columns), company_code_master, ProjectData, DaywiseTask, TICKET and TICKET_TRACKING, and the mobile account, project, project-task, favorite and task access tables. The MFA flow also needs the mobile account updates used to persist authenticator enrollment and replay protection. Keep task and project updates with the legacy app account for this delivery.
4. Set SPRING_PROFILES_ACTIVE=scm-mobile-auth. Inject SCM_MOBILE_AUTH_KEY (a random 32-byte key, base64 encoded), SCM_MOBILE_AUTH_JDBC_URL (jdbc:mysql://host:port/schema with no query parameters), SCM_MOBILE_AUTH_JDBC_USER and SCM_MOBILE_AUTH_JDBC_PASSWORD. The separate mobile JDBC connection verifies the MySQL certificate and hostname. Configure the trust store for the staging CA if needed.
5. Use the approved HTTPS SMS sink with SCM_MOBILE_AUTH_DELIVERY_URL and SCM_MOBILE_AUTH_DELIVERY_BEARER. For approved directory test accounts, configure SCM_MOBILE_AUTH_AD_URL, SCM_MOBILE_AUTH_AD_COMPANY and SCM_MOBILE_AUTH_AD_REALM. Confirm the single-company directory configuration with the identity owner. TLS can terminate at trusted ingress if embedded Tomcat is configured to recognize the secure request from that ingress. Restrict direct access to the origin and ensure ingress controls forwarded protocol headers.
6. Provision a Developer and a reviewer or manager in the first company, and a Developer with the same username in the second company. Assign the configured SMS or authenticator proof to at least one account. Provision scm_mobile_account using the exact LOGINMASTER.LOGINID and verified company code. To generate a local mobile password hash, compile and run Provision.java against target/classes with its inherited legacy libraries available on the classpath where needed. The tool reads the password interactively. Supply fixture account access privately.
7. Attach separate positive project and task grants to each account by exact ProjectData.SR_NO and DaywiseTask.SR_NO. Populate scm_mobile_project_task in the matching company with both exact IDs. Ensure the stored assignee and assigner values reflect the approved legacy account names. Seed at least 31 eligible records in a project and a task queue to verify the first cursor. Set up personal incident records with the verified requester and company. Workspace dates represent legacy local wall-clock time.
8. To revoke a test account, disable its mobile profile. Increment its revision on password or MFA policy changes. To reset a disposable cohort, remove the approved project-task links and project and task grants, restore the designated legacy fixture records, and reprovision the mapped accounts. Reset disposable records by exact ID and company. Keep full-team and external company data outside the cohort.

The external health route is GET /mobile/v1/health under the same context. It verifies that Boot can query the scoped identity store and reports 503 when that check fails. Confirm the Projects, My work and workspace data paths with the smoke tests.

## API examples and smoke checks

Examples use HTTPS and assume a root deployment. Prefix the paths with /SCM if it is the deployed context. Send JSON with Content-Type application/json and include Authorization: Bearer SESSION_TOKEN after successful proof.

| Request | Expected result |
| --- | --- |
| POST sign-in with {"companyCode":"QA-A","username":"alex","password":"<private>"} | 200 authenticated with sessionToken, epoch-millisecond expiresAt and identity, or 202 challenge/enrollment |
| POST challenge/verify with {"challengeId":"<from challenge>","code":"<from sink or authenticator>"} | 200 authenticated after final proof |
| POST challenge/resend with {"challengeId":"<from SMS challenge>"} | 202 challenge when the challenge permits resend |
| GET session | 200 authenticated with current identity and expiry |
| GET profile | 200 profile with email, phone, location, site, department and subdepartment |
| GET workspace | 200 workspace with statuses and activity |
| POST projects/list with {} or {"before":120} | 200 projects with items and exclusive next or null |
| POST projects/detail with {"id":120} | 200 project with the exact granted item |
| POST projects/tasks with {"id":120} | 200 assigned-tasks with projectId 120, items and next |
| POST tasks/assigned-to-me, tasks/assigned-by-me or tasks/completed with {} | 200 assigned-tasks with items and next |
| POST sign-out with {} | 204, followed by a 401 for the old bearer |
| Read a project known to exist only in the second company | 404 {"kind":"rejected","reason":"project-not-found"} |
| Read a task queue as a signed-in account without task access | 403 {"kind":"rejected","reason":"forbidden"} |

Configure the mobile staging build with EXPO_PUBLIC_SCM_AUTH_URL=https://HOST/mobile/v1/auth/ and EXPO_PUBLIC_SCM_URL=https://HOST/ using their exact externally routed paths. Turn off the mobile fixture mode. Open the legacy login page and one data-backed JSP, then exercise sign-in and proof, pending-proof denial, session restore, profile, workspace, two pages of Projects and My work, project List/Board/Timeline, and logout. Check the returned IDs against staging MySQL and verify a cross-company denial and a missing-grant denial. Record the deployed commit, actual URLs, migration ledger and smoke results together.
