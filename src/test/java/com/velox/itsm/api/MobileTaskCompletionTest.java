package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.sql.DataSource;

import org.h2.jdbcx.JdbcDataSource;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.orm.hibernate5.HibernateTransactionManager;
import org.springframework.orm.hibernate5.LocalSessionFactoryBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.MobileDeviceToken;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.ReviseDateHistory;
import com.velox.itsm.model.TaskOverdueDelivery;
import com.velox.itsm.model.Update_Todays_Progress;
import com.velox.itsm.model.loginmaster;
import com.velox.itsm.model.mail_config;

class MobileTaskCompletionTest {
	private final MobileUserClaims developer = user("dev", "Developer", "Alpha", "Developer");
	private final MobileUserClaims lead = user("lead", "Lead", "Alpha", "Team Lead");
	private final MobileUserClaims manager = user("manager", "Manager", "Alpha", "Project Manager");
	private final MobileUserClaims outsider = user("lead", "Lead", "Beta", "MD");
	private SessionFactory sessions;
	private TransactionTemplate transactions;
	private DataSource dataSource;
	private JdbcTemplate jdbc;
	private HibernateTransactionManager txManager;
	private MobileTaskCompletionService approvals;
	private MobilePmsService pms;
	private MobileOverdueNotificationService overdue;
	private MobileTaskCompletionReconciliationService reconciliation;
	private JdbcTemplate mysqlAdmin;
	private String mysqlSchema;

	@BeforeEach
	void setup() throws Exception {
		String mysqlPort = System.getProperty("scm.qa.mysql.port");
		DataSource source;
		if (mysqlPort == null) {
			JdbcDataSource h2 = new JdbcDataSource();
			h2.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
			source = h2;
		} else {
			int port = Integer.parseInt(mysqlPort);
			if (port < 1024 || port > 65535 || port == 3306) {
				throw new IllegalArgumentException("Use the non-default port of a disposable MySQL server");
			}
			String host = "jdbc:mysql://127.0.0.1:" + port + "/";
			String password = System.getenv().getOrDefault("SCM_QA_MYSQL_PASSWORD", "");
			mysqlAdmin = new JdbcTemplate(new DriverManagerDataSource(host, "root", password));
			String schema = "pms_approval_test_" + UUID.randomUUID().toString().replace("-", "");
			mysqlAdmin.execute("CREATE DATABASE " + schema);
			mysqlSchema = schema;
			source = new DriverManagerDataSource(host + schema, "root", password);
		}
		LocalSessionFactoryBuilder builder = new LocalSessionFactoryBuilder(source);
		builder.setProperty("hibernate.dialect", mysqlSchema == null
				? "org.hibernate.dialect.H2Dialect" : "org.hibernate.dialect.MySQL8Dialect");
		builder.setProperty("hibernate.hbm2ddl.auto", mysqlSchema == null ? "create-drop" : "create");
		builder.addAnnotatedClasses(DaywiseTask.class, Update_Todays_Progress.class,
				MobileTaskApiState.class, ProjectData.class, MobileProjectApiState.class,
				TaskOverdueDelivery.class, MobileDeviceToken.class, ReviseDateHistory.class,
				mail_config.class, loginmaster.class);
		sessions = builder.buildSessionFactory();
		HibernateTransactionManager manager = new HibernateTransactionManager(sessions);
		manager.afterPropertiesSet();
		txManager = manager;
		dataSource = source;
		transactions = new TransactionTemplate(manager);
		jdbc = new JdbcTemplate(source);
		approvals = new MobileTaskCompletionService(source, true);
		pms = new MobilePmsService(sessions, approvals);
		overdue = new MobileOverdueNotificationService(sessions, true, approvals);
		reconciliation = new MobileTaskCompletionReconciliationService(sessions, manager, approvals);

		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE) VALUES"
				+ " (1,'Alpha','dev','Developer','true','Developer'),"
				+ " (2,'Alpha','lead','Lead','true','Team Lead'),"
				+ " (3,'Alpha','manager','Manager','true','Project Manager'),"
				+ " (4,'Beta','lead','Lead','true','MD')");
		inTransaction(() -> {
			for (int id : List.of(10, 11, 12, 13)) {
				DaywiseTask task = new DaywiseTask();
				task.setSR_NO(id);
				task.setTask_ID("FIXTURE-" + id);
				task.setSTATUS(id == 13 ? "Completed" : "Pending");
				task.setDEVELOPER_NAME("Developer");
				task.setTEAM_LEADER("Lead");
				task.setASSIGNBY("Manager");
				sessions.getCurrentSession().save(task);
			}
			return null;
		});
		try (Connection connection = source.getConnection()) {
			ScriptUtils.executeSqlScript(connection, new FileSystemResource("ops/mysql/001-mobile-task-completion.sql"));
			ScriptUtils.executeSqlScript(connection, new FileSystemResource("ops/mysql/004-mobile-task-completion-reviewer-fallback.sql"));
			if (mysqlSchema != null) {
				String trigger = Files.readString(Path.of("ops/mysql/002-mobile-task-completion-guard.sql"))
						.replace("DELIMITER $$", "").replace("DELIMITER ;", "").replace("END$$", "END");
				try (Statement statement = connection.createStatement()) {
					statement.execute(trigger);
				}
			}
		}
		jdbc.update("INSERT INTO mobile_task_completion (task_id, company_name, assignee_id, lead_id, manager_id, assigner_id,"
				+ " admin_escalated_at) VALUES (10,'Alpha',1,2,3,3,NULL),"
				+ " (11,'Alpha',1,2,3,3,'2026-12-14T09:00:00Z')");
	}

	@AfterEach
	void close() {
		try {
			if (sessions != null) {
				sessions.close();
			}
		} finally {
			if (mysqlSchema != null) {
				mysqlAdmin.execute("DROP DATABASE " + mysqlSchema);
			}
		}
	}

	@Test
	void teamLeadApprovalClosesOnlyTheEnrolledTaskAndRetainsLegacyCompletion() {
		assertEquals("OPEN", completion(pmsDetail(10, developer)).get("stage"));
		assertEquals(true, completion(pmsDetail(10, developer)).get("canSubmit"));
		assertFalse(pmsDetail(13, developer).containsKey("completion"));
		assertEquals(HttpStatus.FORBIDDEN, assertThrows(MobileApiException.class, () -> pmsDetail(10, outsider)).getStatus());
		assertEquals(HttpStatus.FORBIDDEN, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.getCompletionReviews(outsider, null))).getStatus());
		assertTrue(inTransaction(() -> approvals.permissions(lead)).contains(MobileTaskCompletionService.REVIEW_CAPABILITY));
		assertFalse(inTransaction(() -> approvals.permissions(outsider)).contains(MobileTaskCompletionService.REVIEW_CAPABILITY));
		assertEquals(HttpStatus.CONFLICT, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.completeTask(10, developer))).getStatus());
		assertEquals(HttpStatus.CONFLICT, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.updateTaskStatus(10, Map.of("status", "Completed"), developer))).getStatus());
		if (mysqlSchema != null) {
			assertThrows(org.springframework.dao.DataAccessException.class, () ->
					jdbc.update("UPDATE DaywiseTask SET STATUS='Completed' WHERE SR_NO=10"));
			assertThrows(org.springframework.dao.DataAccessException.class, () ->
					jdbc.update("UPDATE DaywiseTask SET DEVELOPER_NAME='Replacement' WHERE SR_NO=10"));
		}

		Map<String, Object> submitted = advance(10, "0", "request-a", "submit", null, developer);
		assertEquals("LEAD_REVIEW", submitted.get("stage"));
		assertEquals(submitted, advance(10, "0", "request-a", "submit", null, developer));
		assertEquals("Pending", status(10));
		assertTrue(inTransaction(() -> pms.getAssignedToMe(developer)).stream().anyMatch(row -> row.get("id").equals(10)));
		assertEquals(10, reviewItems(lead).get(0).get("id"));
		assertEquals(0, reviewItems(manager).size());
		assertEquals(HttpStatus.FORBIDDEN, assertThrows(MobileApiException.class,
				() -> advance(10, "1", "wrong-review", "approve", null, manager)).getStatus());

		Map<String, Object> approved = advance(10, "1", "lead-approve", "approve", null, lead);
		assertEquals("COMPLETED", approved.get("stage"));
		assertEquals("Completed", status(10));
		assertEquals("Pending", status(11));
		assertTrue(inTransaction(() -> pms.getCompletedTasks(developer)).stream().anyMatch(row -> row.get("id").equals(10)));
		assertEquals(1, logCount(10));
		assertEquals(approved, advance(10, "1", "lead-approve", "approve", null, lead));
		assertEquals(1, logCount(10));
		assertEquals("Completed", inTransaction(() -> pms.completeTask(12, developer)).get("status"));
	}

	@Test
	void escalatedTaskStaysOpenAfterLeadApprovalAndKeepsPreviousAttempts() {
		assertEquals("LEAD_REVIEW", advance(11, "0", "submit-1", "submit", null, developer).get("stage"));
		Map<String, Object> returned = advance(11, "1", "return-1", "return", "Add evidence", lead);
		assertEquals("CHANGES_REQUESTED", returned.get("stage"));
		assertEquals(HttpStatus.CONFLICT, assertThrows(MobileApiException.class,
				() -> advance(11, "1", "return-1", "return", "Different reason", lead)).getStatus());
		Map<String, Object> again = advance(11, "2", "submit-2", "submit", null, developer);
		assertEquals(true, again.get("managerRequired"));
		assertEquals(null, again.get("returned"));
		assertEquals("MANAGER_REVIEW", advance(11, "3", "lead-2", "approve", null, lead).get("stage"));
		assertEquals("Pending", status(11));
		assertEquals(11, reviewItems(manager).get(0).get("id"));
		assertEquals(HttpStatus.CONFLICT, assertThrows(MobileApiException.class,
				() -> advance(11, "3", "stale", "approve", null, manager)).getStatus());
		assertEquals("COMPLETED", advance(11, "4", "manager-2", "approve", null, manager).get("stage"));
		assertEquals("Completed", status(11));
		assertEquals(5, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_task_completion_event WHERE task_id=11", Integer.class));
	}

	@Test
	void duplicateConcurrentSubmissionReturnsOneReceiptAndFailedCloseRollsBack() throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		Callable<Map<String, Object>> submit = () -> {
			start.await();
			return advance(10, "0", "single-submission", "submit", null, developer);
		};
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<Map<String, Object>> a = pool.submit(submit);
			Future<Map<String, Object>> b = pool.submit(submit);
			start.countDown();
			assertEquals(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
		} finally {
			pool.shutdownNow();
		}
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_task_completion_event WHERE task_id=10", Integer.class));

		jdbc.execute("ALTER TABLE Update_Todays_Progress ADD CHECK (STATUS <> 'Completed')");
		assertThrows(RuntimeException.class, () -> advance(10, "1", "close-1", "approve", null, lead));
		assertEquals("Pending", status(10));
		assertEquals("LEAD_REVIEW", completion(pmsDetail(10, lead)).get("stage"));
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_task_completion_event WHERE task_id=10", Integer.class));
	}

	@Test
	void createTaskAutoEnrollsProjectTasksAndHonorsIdempotency() {
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = '3' WHERE LOGINID = 1");
		int projectId = createTestProject("2");
		String futureDue = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();
		MobileCreateTaskRequest req = taskRequest(projectId, "1", null, futureDue, "VPN Rollout");

		Map<String, Object> created = inTransaction(() -> pms.createTask(req, manager, "create-enroll-1"));
		int taskId = ((Number) created.get("id")).intValue();
		assertEquals("Pending", created.get("status"));
		assertEquals(false, created.get("reassignable"));
		assertEquals(projectId, created.get("projectId"));
		assertEquals("OPEN", completion(created).get("stage"));
		assertEquals("0", completion(created).get("revision"));
		assertEquals(false, completion(created).get("managerRequired"));

		Map<String, Object> detail = pmsDetail(taskId, developer);
		assertEquals(true, completion(detail).get("canSubmit"));
		assertEquals(false, completion(detail).get("canReview"));
		assertTrue(inTransaction(() -> pms.getAssignedToMe(developer)).stream()
				.anyMatch(row -> Integer.valueOf(taskId).equals(row.get("id")) && row.containsKey("completion")));
		assertTrue(inTransaction(() -> pms.getAssignedByMe(manager)).stream()
				.anyMatch(row -> Integer.valueOf(taskId).equals(row.get("id")) && row.containsKey("completion")));

		Map<String, Object> scopeRow = jdbc.queryForMap(
				"SELECT assignee_id, lead_id, manager_id, assigner_id, stage, revision, attempt "
						+ "FROM mobile_task_completion WHERE task_id = ?", taskId);
		assertEquals(1, ((Number) scopeRow.get("assignee_id")).intValue());
		assertEquals(2, ((Number) scopeRow.get("lead_id")).intValue());
		assertEquals(3, ((Number) scopeRow.get("manager_id")).intValue());
		assertEquals(3, ((Number) scopeRow.get("assigner_id")).intValue());
		assertEquals("OPEN", scopeRow.get("stage"));
		assertEquals(0L, ((Number) scopeRow.get("revision")).longValue());
		assertEquals(0L, ((Number) scopeRow.get("attempt")).longValue());

		Map<String, Object> replay = inTransaction(() -> pms.createTask(req, manager, "create-enroll-1"));
		assertEquals(taskId, ((Number) replay.get("id")).intValue());
		assertEquals("OPEN", completion(replay).get("stage"));
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM DaywiseTask WHERE SR_NO = ?", Integer.class, taskId));
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_task_completion WHERE task_id = ?", Integer.class, taskId));

		MobileCreateTaskRequest differentReviewer = taskRequest(projectId, "1", "3", "2026-12-20T10:00:00Z", "VPN Rollout");
		MobileApiException conflict = assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.createTask(differentReviewer, manager, "create-enroll-1")));
		assertEquals(HttpStatus.CONFLICT, conflict.getStatus());
	}

	@Test
	void createTaskRejectsInvalidOrSelfReviewingTeamLeadAndSupportsStandaloneRules() {
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE) VALUES"
				+ " (6,'Alpha','inactive','Inactive','false','Team Lead')");
		int projectWithoutLead = createTestProject(null);
		int beforeCount = jdbc.queryForObject("SELECT COUNT(*) FROM DaywiseTask", Integer.class);

		MobileCreateTaskRequest missingLead = taskRequest(projectWithoutLead, "1", null, "2026-12-20T10:00:00Z", "Missing lead");
		assertEquals(HttpStatus.BAD_REQUEST, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.createTask(missingLead, manager, "bad-1"))).getStatus());

		MobileCreateTaskRequest selfLead = taskRequest(projectWithoutLead, "1", "1", "2026-12-20T10:00:00Z", "Self lead");
		assertEquals(HttpStatus.BAD_REQUEST, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.createTask(selfLead, manager, "bad-2"))).getStatus());

		MobileCreateTaskRequest crossCompanyLead = taskRequest(projectWithoutLead, "1", "4", "2026-12-20T10:00:00Z", "Cross lead");
		assertEquals(HttpStatus.BAD_REQUEST, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.createTask(crossCompanyLead, manager, "bad-3"))).getStatus());

		MobileCreateTaskRequest inactiveLead = taskRequest(projectWithoutLead, "1", "6", "2026-12-20T10:00:00Z", "Inactive lead");
		assertEquals(HttpStatus.BAD_REQUEST, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.createTask(inactiveLead, manager, "bad-4"))).getStatus());

		MobileCreateTaskRequest nameOnlyLead = taskRequest(projectWithoutLead, "1", null, "2026-12-20T10:00:00Z", "Name lead");
		nameOnlyLead.setTeamLeader("Lead");
		assertEquals(HttpStatus.BAD_REQUEST, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.createTask(nameOnlyLead, manager, "bad-5"))).getStatus());

		assertEquals(beforeCount, jdbc.queryForObject("SELECT COUNT(*) FROM DaywiseTask", Integer.class));

		MobileCreateTaskRequest standaloneWithLead = standaloneRequest("1", "2", "Standalone Enrolled");
		Map<String, Object> enrolledStandalone = inTransaction(() -> pms.createTask(standaloneWithLead, manager, "sa-1"));
		assertEquals("OPEN", completion(enrolledStandalone).get("stage"));

		MobileCreateTaskRequest standaloneLegacy = standaloneRequest("1", null, "Standalone Legacy");
		Map<String, Object> legacyStandalone = inTransaction(() -> pms.createTask(standaloneLegacy, manager, "sa-2"));
		assertFalse(legacyStandalone.containsKey("completion"));
	}

	@Test
	void overdueAdminEscalationMarksCompletionAndRequiresManagerApproval() {
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = '3' WHERE LOGINID = 1");
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE) VALUES"
				+ " (5,'Alpha','md','MDUser','true','MD')");
		int projectId = createTestProject("2");
		String overdueDueAt = Instant.now().minus(4, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();
		MobileCreateTaskRequest req = taskRequest(projectId, "1", null, overdueDueAt, "Overdue Escalation");
		Map<String, Object> created = inTransaction(() -> pms.createTask(req, manager, "overdue-1"));
		int taskId = ((Number) created.get("id")).intValue();

		inTransaction(() -> {
			overdue.scanOverdueTasks();
			return null;
		});
		String escalatedAt = jdbc.queryForObject(
				"SELECT admin_escalated_at FROM mobile_task_completion WHERE task_id = ?", String.class, taskId);
		assertTrue(escalatedAt != null && !escalatedAt.isBlank());

		Map<String, Object> submitted = advance(taskId, "0", "sub-esc", "submit", null, developer);
		assertEquals("LEAD_REVIEW", submitted.get("stage"));
		assertEquals(true, submitted.get("managerRequired"));

		Map<String, Object> afterLead = advance(taskId, "1", "lead-esc", "approve", null, lead);
		assertEquals("MANAGER_REVIEW", afterLead.get("stage"));
		assertEquals("Pending", status(taskId));

		Map<String, Object> afterMgr = advance(taskId, "2", "mgr-esc", "approve", null, manager);
		assertEquals("COMPLETED", afterMgr.get("stage"));
		assertEquals("Completed", status(taskId));
	}

	@Test
	void reconciliationEnrollsVerifiedOpenTasksOnceAndReportsUnresolved() {
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = '3' WHERE LOGINID = 1");
		int projectId = createTestProject("2");
		inTransaction(() -> {
			SessionFactory sf = sessions;
			for (int id : List.of(20, 21, 22)) {
				DaywiseTask task = new DaywiseTask();
				task.setSR_NO(id);
				task.setTask_ID("REC-" + id);
				task.setPROJECT_ID(id == 20 || id == 22 ? projectId : null);
				task.setSTATUS("Pending");
				task.setDEVELOPER_NAME("Developer");
				task.setTEAM_LEADER("Lead");
				task.setASSIGNBY("Manager");
				sf.getCurrentSession().save(task);
			}
			for (int id : List.of(20, 22)) {
				MobileTaskApiState state = new MobileTaskApiState();
				state.setTaskSrNo(id);
				state.setCompany("Alpha");
				state.setActorLoginId(3);
				state.setAssigneeLoginId(1);
				state.setRevision(1L);
				state.setCreatedAt(java.time.LocalDateTime.now());
				state.setUpdatedAt(java.time.LocalDateTime.now());
				sf.getCurrentSession().save(state);
			}
			return null;
		});

		Map<String, Object> dryRun = reconciliation.reconcileOpenTasks("Alpha", true, List.of(22), List.of(20, 21, 22));
		assertEquals(true, dryRun.get("dryRun"));
		assertEquals(0, dryRun.get("enrolledCount"));
		assertEquals(List.of(20), dryRun.get("wouldEnrollTaskIds"));
		assertEquals(List.of(22), dryRun.get("skippedLegacyTaskIds"));
		assertEquals(1, dryRun.get("unresolvedCount"));
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_task_completion WHERE task_id IN (20,21,22)", Integer.class));

		Map<String, Object> actual = reconciliation.reconcileOpenTasks("Alpha", false, List.of(22), List.of(20, 21, 22));
		assertEquals(List.of(20), actual.get("enrolledTaskIds"));
		assertEquals(List.of(22), actual.get("skippedLegacyTaskIds"));
		assertEquals(1, actual.get("unresolvedCount"));
		assertEquals("OPEN", completion(pmsDetail(20, developer)).get("stage"));
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_task_completion WHERE task_id IN (21,22)", Integer.class));

		Map<String, Object> rerun = reconciliation.reconcileOpenTasks("Alpha", false, List.of(22), List.of(20, 21, 22));
		assertEquals(0, rerun.get("enrolledCount"));
		assertEquals(1, rerun.get("alreadyEnrolledCount"));

		// Verify reconciliation also preserves MD-stage overdue escalations (matching live MD scheduler)
		inTransaction(() -> {
			SessionFactory sf = sessions;
			DaywiseTask mdEscTask = new DaywiseTask();
			mdEscTask.setSR_NO(23);
			mdEscTask.setTask_ID("REC-23");
			mdEscTask.setPROJECT_ID(projectId);
			mdEscTask.setSTATUS("Pending");
			mdEscTask.setDEVELOPER_NAME("Developer");
			mdEscTask.setTEAM_LEADER("Lead");
			mdEscTask.setASSIGNBY("Manager");
			sf.getCurrentSession().save(mdEscTask);

			MobileTaskApiState state = new MobileTaskApiState();
			state.setTaskSrNo(23);
			state.setCompany("Alpha");
			state.setActorLoginId(3);
			state.setAssigneeLoginId(1);
			state.setRevision(1L);
			state.setCreatedAt(java.time.LocalDateTime.now());
			state.setUpdatedAt(java.time.LocalDateTime.now());
			sf.getCurrentSession().save(state);

			com.velox.itsm.model.TaskOverdueDelivery mdDelivery = new com.velox.itsm.model.TaskOverdueDelivery();
			mdDelivery.setEventKey("md-esc-rec-23");
			mdDelivery.setCompany("Alpha");
			mdDelivery.setTaskSrNo(23);
			mdDelivery.setTaskKey("REC-23");
			mdDelivery.setDueAt(java.time.LocalDateTime.now().minusDays(3));
			mdDelivery.setDeadlineKey("dl-23");
			mdDelivery.setStage("MD");
			mdDelivery.setRecipientKey("5");
			mdDelivery.setChannel("IN_APP");
			mdDelivery.setDeliveryStatus("DELIVERED");
			mdDelivery.setAttempts(1);
			mdDelivery.setCreatedAt(java.time.LocalDateTime.now());
			mdDelivery.setUpdatedAt(java.time.LocalDateTime.now());
			sf.getCurrentSession().save(mdDelivery);
			return null;
		});
		Map<String, Object> mdReconcile = reconciliation.reconcileOpenTasks("Alpha", false, List.of(), List.of(23));
		assertEquals(List.of(23), mdReconcile.get("enrolledTaskIds"));
		String mdEscAt = jdbc.queryForObject(
				"SELECT admin_escalated_at FROM mobile_task_completion WHERE task_id = 23", String.class);
		assertTrue(mdEscAt != null && !mdEscAt.isBlank());
	}

	@Test
	void createTaskValidatesManagerIdAndHandlesManagerMatchingTeamLead() {
		int projectId = createTestProject("2");
		int beforeCount = jdbc.queryForObject("SELECT COUNT(*) FROM DaywiseTask", Integer.class);

		MobileCreateTaskRequest badMgr = taskRequest(projectId, "1", "2", "2026-12-20T10:00:00Z", "Self Manager");
		badMgr.setManagerId("1");
		assertEquals(HttpStatus.BAD_REQUEST, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.createTask(badMgr, manager, "mgr-bad-1"))).getStatus());

		MobileCreateTaskRequest leadAsMgr = taskRequest(projectId, "1", "2", "2026-12-20T10:00:00Z", "Lead Manager");
		leadAsMgr.setManagerId("2");
		assertEquals(HttpStatus.BAD_REQUEST, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.createTask(leadAsMgr, manager, "mgr-bad-2"))).getStatus());

		MobileCreateTaskRequest crossMgr = taskRequest(projectId, "1", "2", "2026-12-20T10:00:00Z", "Cross Manager");
		crossMgr.setManagerId("4");
		assertEquals(HttpStatus.BAD_REQUEST, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.createTask(crossMgr, manager, "mgr-bad-3"))).getStatus());

		assertEquals(beforeCount, jdbc.queryForObject("SELECT COUNT(*) FROM DaywiseTask", Integer.class));

		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = '2' WHERE LOGINID = 1");
		MobileCreateTaskRequest sameLeadAndReportingMgr = taskRequest(
				projectId, "1", "2", "2026-12-20T10:00:00Z", "Lead Covers Reporting");
		Map<String, Object> created = inTransaction(() -> pms.createTask(sameLeadAndReportingMgr, manager, "mgr-lead-ok"));
		int taskId = ((Number) created.get("id")).intValue();
		Map<String, Object> row = jdbc.queryForMap(
				"SELECT lead_id, manager_id, manager_source FROM mobile_task_completion WHERE task_id = ?", taskId);
		assertEquals(2, ((Number) row.get("lead_id")).intValue());
		assertEquals(3, ((Number) row.get("manager_id")).intValue());
		assertEquals("PROJECT_MANAGER", row.get("manager_source"));

		MobileCreateTaskRequest standaloneSameLead = standaloneRequest("1", "2", "Standalone Lead Overlap");
		Map<String, Object> standaloneCreated = inTransaction(() -> pms.createTask(standaloneSameLead, manager, "mgr-sa-lead"));
		int standaloneId = ((Number) standaloneCreated.get("id")).intValue();
		assertEquals(null, jdbc.queryForObject(
				"SELECT manager_id FROM mobile_task_completion WHERE task_id = ?", Integer.class, standaloneId));

		MobileCreateTaskRequest explicitMgr = taskRequest(projectId, "1", "2", "2026-12-20T10:00:00Z", "Explicit Manager");
		explicitMgr.setManagerId("3");
		Map<String, Object> createdWithMgr = inTransaction(() -> pms.createTask(explicitMgr, manager, "mgr-explicit-ok"));
		int taskWithMgrId = ((Number) createdWithMgr.get("id")).intValue();
		Map<String, Object> explicitRow = jdbc.queryForMap(
				"SELECT manager_id, manager_source FROM mobile_task_completion WHERE task_id = ?", taskWithMgrId);
		assertEquals(3, ((Number) explicitRow.get("manager_id")).intValue());
		assertEquals("EXPLICIT_REQUEST", explicitRow.get("manager_source"));
	}

	@Test
	void enrolledTasksBlockLegacyMutationsAndWorkLogFollowsStage() {
		int projectId = createTestProject("2");
		MobileCreateTaskRequest req = taskRequest(projectId, "1", "2", "2026-12-20T10:00:00Z", "Stage Guards");
		Map<String, Object> created = inTransaction(() -> pms.createTask(req, manager, "guard-1"));
		int taskId = ((Number) created.get("id")).intValue();

		inTransaction(() -> pms.addWorkLog(taskId, "Initial work", developer));
		assertEquals(HttpStatus.CONFLICT, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.completeTask(taskId, developer))).getStatus());
		assertEquals(HttpStatus.CONFLICT, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.reassignTask(taskId, "Lead", "2", manager, null))).getStatus());
		assertEquals(HttpStatus.CONFLICT, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.updateTaskStatus(taskId, Map.of("status", "Completed"), manager))).getStatus());
		assertEquals(HttpStatus.CONFLICT, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.deleteTask(taskId, manager))).getStatus());

		advance(taskId, "0", "guard-sub-1", "submit", null, developer);
		assertEquals(HttpStatus.FORBIDDEN, assertThrows(MobileApiException.class, () ->
				inTransaction(() -> pms.addWorkLog(taskId, "During review", developer))).getStatus());

		advance(taskId, "1", "guard-ret-1", "return", "Need details", lead);
		inTransaction(() -> pms.addWorkLog(taskId, "Updated after return", developer));
	}

	@Test
	void nonUniqueNameBackfilledTasksStayVisibleInPersonalQueuesAndScopedByCompany() {
		int alphaProject = createTestProject("3");
		inTransaction(() -> {
			DaywiseTask alphaTask = new DaywiseTask();
			alphaTask.setSR_NO(30);
			alphaTask.setTask_ID("ALPHA-30");
			alphaTask.setPROJECT_ID(alphaProject);
			alphaTask.setSTATUS("Pending");
			alphaTask.setDEVELOPER_NAME("Lead");
			alphaTask.setTEAM_LEADER("Manager");
			alphaTask.setASSIGNBY("Manager");
			sessions.getCurrentSession().save(alphaTask);

			DaywiseTask betaTask = new DaywiseTask();
			betaTask.setSR_NO(31);
			betaTask.setTask_ID("BETA-31");
			betaTask.setSTATUS("Pending");
			betaTask.setDEVELOPER_NAME("Lead");
			betaTask.setASSIGNBY("Outsider");
			sessions.getCurrentSession().save(betaTask);

			MobileTaskApiState betaState = new MobileTaskApiState();
			betaState.setTaskSrNo(31);
			betaState.setCompany("Beta");
			betaState.setActorLoginId(4);
			betaState.setAssigneeLoginId(4);
			betaState.setRevision(1L);
			betaState.setCreatedAt(java.time.LocalDateTime.now());
			betaState.setUpdatedAt(java.time.LocalDateTime.now());
			sessions.getCurrentSession().save(betaState);
			return null;
		});
		jdbc.update("INSERT INTO mobile_task_completion (task_id, company_name, assignee_id, lead_id, manager_id, assigner_id)"
				+ " VALUES (30,'Alpha',2,3,NULL,3)");

		List<Map<String, Object>> leadAssignedToMe = inTransaction(() -> pms.getAssignedToMe(lead));
		assertTrue(leadAssignedToMe.stream().anyMatch(row -> Integer.valueOf(30).equals(row.get("id"))
				&& "OPEN".equals(completion(row).get("stage"))));
		assertFalse(leadAssignedToMe.stream().anyMatch(row -> Integer.valueOf(31).equals(row.get("id"))));

		Map<String, Object> alphaReconcile = reconciliation.reconcileOpenTasks("Alpha", true, null, List.of(30, 31));
		assertEquals(0, alphaReconcile.get("unresolvedCount"));
		assertEquals(1, alphaReconcile.get("alreadyEnrolledCount"));
	}

	@Test
	void disabledCompletionFeatureLeavesCreationLegacyAndRejectsReconciliation() {
		MobileTaskCompletionService disabledApprovals = new MobileTaskCompletionService(dataSource, false);
		MobilePmsService legacyPms = new MobilePmsService(sessions, disabledApprovals);
		MobileTaskCompletionReconciliationService disabledReconciliation =
				new MobileTaskCompletionReconciliationService(sessions, txManager, disabledApprovals);

		int projectId = createTestProject("2");
		MobileCreateTaskRequest req = taskRequest(projectId, "1", null, "2026-12-20T10:00:00Z", "Legacy Mode");
		Map<String, Object> created = inTransaction(() -> legacyPms.createTask(req, manager, "disabled-1"));
		int taskId = ((Number) created.get("id")).intValue();
		assertFalse(created.containsKey("completion"));
		assertEquals(0, jdbc.queryForObject(
				"SELECT COUNT(*) FROM mobile_task_completion WHERE task_id = ?", Integer.class, taskId));
		assertEquals(HttpStatus.CONFLICT, assertThrows(MobileApiException.class, () ->
				disabledReconciliation.reconcileOpenTasks("Alpha", false, null, null)).getStatus());
	}

	@Test
	void reviewerFallbackMigrationAddsMetadataColumnsAndEnforcesAuditConstraints() {
		Map<String, Object> row = jdbc.queryForMap(
				"SELECT manager_source, manager_resolved_at, manager_unresolved_reason"
						+ " FROM mobile_task_completion WHERE task_id = 10");
		assertEquals(null, row.get("manager_source"));
		assertEquals(null, row.get("manager_resolved_at"));
		assertEquals(null, row.get("manager_unresolved_reason"));

		jdbc.update("INSERT INTO mobile_task_completion_reviewer_audit"
				+ " (task_id, company_name, stage, revision, attempt, previous_manager_id,"
				+ " selected_manager_id, decision_source, trigger_action, actor_id, reason, decided_at)"
				+ " VALUES (11, 'Alpha', 'OPEN', 0, 0, NULL, 3, 'PROJECT_MANAGER', 'ESCALATION', NULL, NULL, '2026-12-14T09:00:00Z')");
		assertEquals(1, jdbc.queryForObject(
				"SELECT COUNT(*) FROM mobile_task_completion_reviewer_audit WHERE task_id = 11", Integer.class));

		assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
				"INSERT INTO mobile_task_completion_reviewer_audit"
						+ " (task_id, company_name, stage, revision, attempt, previous_manager_id,"
						+ " selected_manager_id, decision_source, trigger_action, decided_at)"
						+ " VALUES (9999, 'Alpha', 'OPEN', 0, 0, NULL, 3, 'PROJECT_MANAGER', 'ESCALATION', '2026-12-14T09:00:00Z')"));
		assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
				"INSERT INTO mobile_task_completion_reviewer_audit"
						+ " (task_id, company_name, stage, revision, attempt, previous_manager_id,"
						+ " selected_manager_id, decision_source, trigger_action, decided_at)"
						+ " VALUES (11, 'Alpha', 'INVALID_STAGE', 0, 0, NULL, 3, 'PROJECT_MANAGER', 'ESCALATION', '2026-12-14T09:00:00Z')"));
		assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
				"INSERT INTO mobile_task_completion_reviewer_audit"
						+ " (task_id, company_name, stage, revision, attempt, previous_manager_id,"
						+ " selected_manager_id, decision_source, trigger_action, decided_at)"
						+ " VALUES (11, 'Alpha', 'OPEN', 0, 0, NULL, 0, 'PROJECT_MANAGER', 'ESCALATION', '2026-12-14T09:00:00Z')"));
	}

	@Test
	void inactiveSecondReviewerCannotSatisfyEscalatedSubmissionOrHoldReviewCapability() {
		assertEquals(true, completion(pmsDetail(11, developer)).get("canSubmit"));
		assertTrue(inTransaction(() -> approvals.permissions(manager)).contains(MobileTaskCompletionService.REVIEW_CAPABILITY));

		jdbc.update("UPDATE LOGINMASTER SET ACTIVE_STATUS = 'false' WHERE LOGINID = 3");

		Map<String, Object> blockedView = completion(pmsDetail(11, developer));
		assertEquals(true, blockedView.get("managerRequired"));
		assertEquals(false, blockedView.get("canSubmit"));
		assertFalse(inTransaction(() -> approvals.permissions(manager)).contains(MobileTaskCompletionService.REVIEW_CAPABILITY));
		assertEquals(HttpStatus.FORBIDDEN, assertThrows(MobileApiException.class,
				() -> inTransaction(() -> pms.getCompletionReviews(manager, null))).getStatus());
		assertEquals(HttpStatus.CONFLICT, assertThrows(MobileApiException.class,
				() -> advance(11, "0", "inactive-mgr-sub", "submit", null, developer)).getStatus());
	}

	@Test
	void escalationResolvesFallbackProjectManagerAndAuditsTransitionsAndKeepsAttemptStable() {
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE) VALUES"
				+ " (5,'Alpha','md','MDUser','true','MD'),"
				+ " (7,'Alpha','pm2','SecondPM','true','Project Manager')");
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = '2' WHERE LOGINID = 1");
		int projectId = createTestProject("2");
		String overdueDueAt = Instant.now().minus(4, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();

		// Simulate pre-existing enrolled project task where manager_id was NULL before day-3 escalation
		inTransaction(() -> {
			DaywiseTask task = new DaywiseTask();
			task.setSR_NO(40);
			task.setTask_ID("ESC-40");
			task.setPROJECT_ID(projectId);
			task.setSTATUS("Pending");
			task.setEND_DATE(overdueDueAt);
			task.setDEVELOPER_NAME("Developer");
			task.setTEAM_LEADER("Lead");
			task.setASSIGNBY("Manager");
			sessions.getCurrentSession().save(task);

			MobileTaskApiState state = new MobileTaskApiState();
			state.setTaskSrNo(40);
			state.setCompany("Alpha");
			state.setActorLoginId(3);
			state.setAssigneeLoginId(1);
			state.setRevision(1L);
			state.setCreatedAt(java.time.LocalDateTime.now());
			state.setUpdatedAt(java.time.LocalDateTime.now());
			sessions.getCurrentSession().save(state);
			return null;
		});
		jdbc.update("INSERT INTO mobile_task_completion (task_id, company_name, assignee_id, lead_id, manager_id, assigner_id)"
				+ " VALUES (40,'Alpha',1,2,NULL,3)");

		// Day-3 overdue scan records MD escalation and resolves fallback PM (id=3)
		inTransaction(() -> {
			overdue.scanOverdueTasks();
			return null;
		});
		Map<String, Object> afterEscalation = jdbc.queryForMap(
				"SELECT manager_id, manager_source, manager_resolved_at, manager_unresolved_reason, admin_escalated_at"
						+ " FROM mobile_task_completion WHERE task_id = 40");
		assertEquals(3, ((Number) afterEscalation.get("manager_id")).intValue());
		assertEquals("PROJECT_MANAGER", afterEscalation.get("manager_source"));
		assertTrue(afterEscalation.get("manager_resolved_at") != null);
		assertEquals(null, afterEscalation.get("manager_unresolved_reason"));
		assertTrue(afterEscalation.get("admin_escalated_at") != null);

		Map<String, Object> devView = completion(pmsDetail(40, developer));
		assertEquals(true, devView.get("managerRequired"));
		assertEquals(true, devView.get("canSubmit"));

		Map<String, Object> submitted = advance(40, "0", "esc-fb-sub", "submit", null, developer);
		assertEquals("LEAD_REVIEW", submitted.get("stage"));

		// Changing project PM mid-attempt keeps the selected reviewer (3) stable for the active attempt
		jdbc.update("UPDATE MOBILE_PROJECT_API_STATE SET PROJECT_MANAGER_LOGINID = 7 WHERE PROJECT_SR_NO = ?", projectId);
		Map<String, Object> afterLead = advance(40, "1", "esc-fb-lead", "approve", null, lead);
		assertEquals("MANAGER_REVIEW", afterLead.get("stage"));
		assertEquals("Pending", status(40));
		assertEquals(40, reviewItems(manager).get(0).get("id"));
		MobileUserClaims secondPm = user("pm2", "SecondPM", "Alpha", "Project Manager");
		assertEquals(HttpStatus.FORBIDDEN, assertThrows(MobileApiException.class,
				() -> reviewItems(secondPm)).getStatus());
		assertEquals(HttpStatus.FORBIDDEN, assertThrows(MobileApiException.class,
				() -> advance(40, "2", "wrong-pm", "approve", null, secondPm)).getStatus());

		Map<String, Object> completed = advance(40, "2", "esc-fb-pm", "approve", null, manager);
		assertEquals("COMPLETED", completed.get("stage"));
		assertEquals("Completed", status(40));

		List<Map<String, Object>> audits = jdbc.queryForList(
				"SELECT selected_manager_id, decision_source, trigger_action FROM mobile_task_completion_reviewer_audit"
						+ " WHERE task_id = 40 ORDER BY id ASC");
		assertEquals(3, audits.size());
		assertEquals("ESCALATION", audits.get(0).get("trigger_action"));
		assertEquals("PROJECT_MANAGER", audits.get(0).get("decision_source"));
		assertEquals("SUBMIT_REVALIDATION", audits.get(1).get("trigger_action"));
		assertEquals("LEAD_APPROVAL_REVALIDATION", audits.get(2).get("trigger_action"));
	}

	@Test
	void distinctReportingManagerRetainsPriorityAndUnresolvedEscalationRecordsReason() {
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, REPORTING_TO_MANAGER) VALUES"
				+ " (5,'Alpha','md','MDUser','true','MD',NULL),"
				+ " (8,'Alpha','rm','ReportingMgr','true','Manager','2')");
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = '8' WHERE LOGINID = 1");
		int projectId = createTestProject("2");
		String overdueDueAt = Instant.now().minus(4, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();

		MobileCreateTaskRequest req = taskRequest(projectId, "1", null, overdueDueAt, "Distinct RM");
		Map<String, Object> created = inTransaction(() -> pms.createTask(req, manager, "rm-priority-1"));
		int rmTaskId = ((Number) created.get("id")).intValue();
		assertEquals(8, jdbc.queryForObject(
				"SELECT manager_id FROM mobile_task_completion WHERE task_id = ?", Integer.class, rmTaskId));
		assertEquals("REPORTING_MANAGER", jdbc.queryForObject(
				"SELECT manager_source FROM mobile_task_completion WHERE task_id = ?", String.class, rmTaskId));

		inTransaction(() -> {
			overdue.scanOverdueTasks();
			return null;
		});
		advance(rmTaskId, "0", "rm-sub", "submit", null, developer);
		advance(rmTaskId, "1", "rm-lead", "approve", null, lead);
		// Unrelated PM (id=3) has no approval authority
		assertEquals(HttpStatus.FORBIDDEN, assertThrows(MobileApiException.class,
				() -> advance(rmTaskId, "2", "pm-denied", "approve", null, manager)).getStatus());
		assertEquals(0, reviewItems(manager).size());

		MobileUserClaims rmUser = user("rm", "ReportingMgr", "Alpha", "Manager");
		assertEquals(rmTaskId, reviewItems(rmUser).get(0).get("id"));
		assertEquals("COMPLETED", advance(rmTaskId, "2", "rm-ok", "approve", null, rmUser).get("stage"));

		// Now verify unresolved reason when Reporting Manager matches Lead and PM is inactive
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = '2' WHERE LOGINID = 1");
		jdbc.update("UPDATE LOGINMASTER SET ACTIVE_STATUS = 'false' WHERE LOGINID = 3");
		inTransaction(() -> {
			DaywiseTask task = new DaywiseTask();
			task.setSR_NO(41);
			task.setTask_ID("UNRES-41");
			task.setPROJECT_ID(projectId);
			task.setSTATUS("Pending");
			task.setEND_DATE(overdueDueAt);
			task.setDEVELOPER_NAME("Developer");
			task.setTEAM_LEADER("Lead");
			task.setASSIGNBY("Manager");
			sessions.getCurrentSession().save(task);

			MobileTaskApiState state = new MobileTaskApiState();
			state.setTaskSrNo(41);
			state.setCompany("Alpha");
			state.setActorLoginId(3);
			state.setAssigneeLoginId(1);
			state.setRevision(1L);
			state.setCreatedAt(java.time.LocalDateTime.now());
			state.setUpdatedAt(java.time.LocalDateTime.now());
			sessions.getCurrentSession().save(state);
			return null;
		});
		jdbc.update("INSERT INTO mobile_task_completion (task_id, company_name, assignee_id, lead_id, manager_id, assigner_id)"
				+ " VALUES (41,'Alpha',1,2,NULL,3)");
		inTransaction(() -> {
			overdue.scanOverdueTasks();
			return null;
		});
		Map<String, Object> unresolvedRow = jdbc.queryForMap(
				"SELECT manager_id, manager_source, manager_unresolved_reason FROM mobile_task_completion WHERE task_id = 41");
		assertEquals(null, unresolvedRow.get("manager_id"));
		assertEquals("UNRESOLVED", unresolvedRow.get("manager_source"));
		assertTrue(String.valueOf(unresolvedRow.get("manager_unresolved_reason")).contains("inactive"));
		assertEquals(false, completion(pmsDetail(41, developer)).get("canSubmit"));
	}

	@Test
	void repairEscalatedOpenTasksDryRunRepairsInPlacePreservingHistoryAndSupportsOperatorDesignation() {
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE) VALUES"
				+ " (5,'Alpha','admin','AlphaAdmin','true','Admin'),"
				+ " (9,'Alpha','alt_mgr','AltMgr','true','Manager')");
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = '2' WHERE LOGINID = 1");
		int projectId = createTestProject("2");
		String escalatedAt = "2026-12-12T08:00:00Z";
		MobileUserClaims alphaAdmin = user("admin", "AlphaAdmin", "Alpha", "Admin");

		inTransaction(() -> {
			SessionFactory sf = sessions;
			for (int id : List.of(50, 51, 52)) {
				DaywiseTask task = new DaywiseTask();
				task.setSR_NO(id);
				task.setTask_ID("REP-" + id);
				task.setPROJECT_ID(id == 52 ? null : projectId);
				task.setSTATUS("Pending");
				task.setDEVELOPER_NAME(id == 52 ? "Lead" : "Developer");
				task.setTEAM_LEADER(id == 52 ? "Outsider" : "Lead");
				task.setASSIGNBY("Manager");
				sf.getCurrentSession().save(task);

				MobileTaskApiState state = new MobileTaskApiState();
				state.setTaskSrNo(id);
				state.setCompany(id == 52 ? "Beta" : "Alpha");
				state.setActorLoginId(id == 52 ? 4 : 3);
				state.setAssigneeLoginId(id == 52 ? 4 : 1);
				state.setRevision(1L);
				state.setCreatedAt(java.time.LocalDateTime.now());
				state.setUpdatedAt(java.time.LocalDateTime.now());
				sf.getCurrentSession().save(state);
			}
			return null;
		});

		// 50: OPEN escalated project task missing manager_id
		// 51: Already in LEAD_REVIEW with escalated timestamp + prior submit event + request_key receipt, missing manager_id
		// 52: Cross-company (Beta) escalated task that must remain untouched by Alpha repair
		jdbc.update("INSERT INTO mobile_task_completion"
				+ " (task_id, company_name, assignee_id, lead_id, manager_id, assigner_id, admin_escalated_at, stage, revision, attempt, manager_required)"
				+ " VALUES (50,'Alpha',1,2,NULL,3,?,'OPEN',0,0,FALSE),"
				+ " (51,'Alpha',1,2,NULL,3,?,'LEAD_REVIEW',1,1,TRUE),"
				+ " (52,'Beta',4,2,NULL,4,?,'OPEN',0,0,FALSE)",
				escalatedAt, escalatedAt, escalatedAt);
		jdbc.update("INSERT INTO mobile_task_completion_event"
				+ " (task_id, revision, attempt, actor_id, actor_name, action, event_kind, event_at, note, request_key, prior_stage, result_stage, manager_required)"
				+ " VALUES (51, 1, 1, 1, 'Developer', 'submit', 'submitted', '2026-12-13T10:00:00Z', '', 'pre-repair-sub', 'OPEN', 'LEAD_REVIEW', TRUE)");

		assertEquals(false, completion(pmsDetail(50, developer)).get("canSubmit"));

		Map<String, Object> dryRun = reconciliation.repairEscalatedOpenTasks("Alpha", true, List.of(50, 51, 52), alphaAdmin);
		assertEquals(true, dryRun.get("dryRun"));
		assertEquals(2, dryRun.get("inspectedCount"));
		assertEquals(0, dryRun.get("repairedCount"));
		assertEquals(List.of(50, 51), dryRun.get("wouldRepairTaskIds"));
		assertEquals(0, dryRun.get("unresolvedCount"));
		assertEquals(null, jdbc.queryForObject("SELECT manager_id FROM mobile_task_completion WHERE task_id = 50", Integer.class));
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> dryItems = (List<Map<String, Object>>) dryRun.get("items");
		assertEquals(2, dryItems.size());
		assertEquals("OPEN", dryItems.get(0).get("currentStage"));
		assertEquals(3, dryItems.get(0).get("proposedReviewer"));
		assertEquals("LEAD_REVIEW", dryItems.get(1).get("currentStage"));
		assertEquals(3, dryItems.get(1).get("proposedReviewer"));

		Map<String, Object> applied = reconciliation.repairEscalatedOpenTasks("Alpha", false, List.of(50, 51, 52), alphaAdmin);
		assertEquals(2, applied.get("repairedCount"));
		assertEquals(List.of(50, 51), applied.get("repairedTaskIds"));
		assertEquals(0, applied.get("unresolvedCount"));

		// Verify escalation timestamp, prior event, and request_key receipt are preserved on 50 & 51, and Beta (52) untouched
		assertEquals(escalatedAt, jdbc.queryForObject(
				"SELECT admin_escalated_at FROM mobile_task_completion WHERE task_id = 50", String.class));
		assertEquals(escalatedAt, jdbc.queryForObject(
				"SELECT admin_escalated_at FROM mobile_task_completion WHERE task_id = 51", String.class));
		assertEquals(null, jdbc.queryForObject(
				"SELECT manager_id FROM mobile_task_completion WHERE task_id = 52", Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT COUNT(*) FROM mobile_task_completion_event WHERE task_id = 51 AND request_key = 'pre-repair-sub'",
				Integer.class));

		// Idempotent replay of original submit receipt on 51 still returns original receipt
		Map<String, Object> replay51 = advance(51, "0", "pre-repair-sub", "submit", null, developer);
		assertEquals("LEAD_REVIEW", replay51.get("stage"));

		// 50 is now submittable; 51 advances from LEAD_REVIEW -> MANAGER_REVIEW -> COMPLETED via repaired PM
		assertEquals(true, completion(pmsDetail(50, developer)).get("canSubmit"));
		assertEquals("MANAGER_REVIEW", advance(51, "1", "rep-lead-51", "approve", null, lead).get("stage"));
		assertEquals("Pending", status(51));
		assertEquals("COMPLETED", advance(51, "2", "rep-mgr-51", "approve", null, manager).get("stage"));
		assertEquals("Completed", status(51));

		// Re-running repair on 50 reuses existing assignment idempotently
		Map<String, Object> secondRun = reconciliation.repairEscalatedOpenTasks("Alpha", false, List.of(50, 51), alphaAdmin);
		assertEquals(0, secondRun.get("repairedCount"));
		assertEquals(1, secondRun.get("reusedCount"));
		assertEquals(List.of(50), secondRun.get("reusedTaskIds"));

		// Unresolved task (standalone escalated with no manager) -> repair reports clear reason, operator designates alt_mgr
		inTransaction(() -> {
			DaywiseTask task = new DaywiseTask();
			task.setSR_NO(53);
			task.setTask_ID("REP-53");
			task.setSTATUS("Pending");
			task.setDEVELOPER_NAME("Developer");
			task.setTEAM_LEADER("Lead");
			task.setASSIGNBY("Manager");
			sessions.getCurrentSession().save(task);
			MobileTaskApiState state = new MobileTaskApiState();
			state.setTaskSrNo(53);
			state.setCompany("Alpha");
			state.setActorLoginId(3);
			state.setAssigneeLoginId(1);
			state.setRevision(1L);
			state.setCreatedAt(java.time.LocalDateTime.now());
			state.setUpdatedAt(java.time.LocalDateTime.now());
			sessions.getCurrentSession().save(state);
			return null;
		});
		jdbc.update("INSERT INTO mobile_task_completion"
				+ " (task_id, company_name, assignee_id, lead_id, manager_id, assigner_id, admin_escalated_at, stage, revision, attempt, manager_required)"
				+ " VALUES (53,'Alpha',1,2,NULL,3,?,'OPEN',0,0,FALSE)", escalatedAt);

		Map<String, Object> unresolvedRepair = reconciliation.repairEscalatedOpenTasks("Alpha", true, List.of(53), alphaAdmin);
		assertEquals(1, unresolvedRepair.get("unresolvedCount"));
		@SuppressWarnings("unchecked")
		Map<String, Object> unresolvedEntry = ((List<Map<String, Object>>) unresolvedRepair.get("unresolved")).get(0);
		assertEquals(53, unresolvedEntry.get("taskId"));
		assertEquals("OPEN", unresolvedEntry.get("currentStage"));
		assertEquals(null, unresolvedEntry.get("proposedReviewer"));
		assertTrue(String.valueOf(unresolvedEntry.get("unresolvedReason")).contains("no linked project"));

		// Operator cannot designate assignee, Lead, or cross-company user
		assertEquals(HttpStatus.BAD_REQUEST, assertThrows(MobileApiException.class,
				() -> inTransaction(() -> pms.designateCompletionReviewer(53, 1, "Invalid assignee", alphaAdmin))).getStatus());
		assertEquals(HttpStatus.BAD_REQUEST, assertThrows(MobileApiException.class,
				() -> inTransaction(() -> pms.designateCompletionReviewer(53, 2, "Invalid lead", alphaAdmin))).getStatus());
		assertEquals(HttpStatus.FORBIDDEN, assertThrows(MobileApiException.class,
				() -> inTransaction(() -> pms.designateCompletionReviewer(53, 9, "Cross-company admin", outsider))).getStatus());

		Map<String, Object> designated = inTransaction(() ->
				pms.designateCompletionReviewer(53, 9, "Assigned by operations", alphaAdmin));
		assertEquals(true, completion(designated).get("canSubmit"));
		assertEquals("OPERATOR_OVERRIDE", jdbc.queryForObject(
				"SELECT manager_source FROM mobile_task_completion WHERE task_id = 53", String.class));
		assertEquals("OPERATOR_DESIGNATION", jdbc.queryForObject(
				"SELECT trigger_action FROM mobile_task_completion_reviewer_audit WHERE task_id = 53", String.class));
	}

	@Test
	void mdStandaloneTaskWithoutTeamLeadEnrollsForCompletionAndAllowsSubmitReviewApprove() {
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, USERNAME, FULL_NAME, COMPANY, ROLE_TYPE, ACTIVE_STATUS) "
				+ "VALUES (10, 'md_test', 'Maya MD', 'Alpha', 'MD', 'true')");
		MobileUserClaims mdClaims = user("md_test", "Maya MD", "Alpha", "MD");

		MobileCreateTaskRequest req = new MobileCreateTaskRequest();
		req.setModule("MD Standalone No Lead");
		req.setAssigneeId("1");
		req.setDueAt(Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString());
		req.setTeamLeader("NA");

		Map<String, Object> created = inTransaction(() -> pms.createTask(req, mdClaims, "md-standalone-1"));
		int taskId = ((Number) created.get("id")).intValue();

		// Created response and developer GET detail both include completion with canSubmit=true
		assertEquals("OPEN", completion(created).get("stage"));
		assertEquals(false, completion(created).get("managerRequired"));

		Map<String, Object> devView = pmsDetail(taskId, developer);
		assertEquals("OPEN", completion(devView).get("stage"));
		assertEquals("0", completion(devView).get("revision"));
		assertEquals(false, completion(devView).get("managerRequired"));
		assertEquals(true, completion(devView).get("canSubmit"));
		assertEquals(false, completion(devView).get("canReview"));

		// Developer submits -> reviewer (MD fallback or reporting manager) sees it in completion-reviews and approves
		Map<String, Object> submitted = advance(taskId, "0", "md-sub-1", "submit", null, developer);
		assertEquals("LEAD_REVIEW", submitted.get("stage"));

		Integer leadId = jdbc.queryForObject(
				"SELECT lead_id FROM mobile_task_completion WHERE task_id = ?", Integer.class, taskId);
		MobileUserClaims reviewer = leadId == 2 ? lead : (leadId == 3 ? manager : mdClaims);
		assertTrue(reviewItems(reviewer).stream().anyMatch(item -> ((Number) item.get("id")).intValue() == taskId));

		Map<String, Object> approved = advance(taskId, "1", "md-app-1", "approve", null, reviewer);
		assertEquals("COMPLETED", approved.get("stage"));
		assertEquals("Completed", status(taskId));
	}

	@Test
	void overduePast24HoursOrDateOnlyDeadlineRequiresProjectManagerEvenWithoutBackgroundScan() {
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = '2' WHERE LOGINID = 1");
		int projectId = createTestProject("2");

		// 1) Overdue by 25 hours without running overdue scanner: Team Lead cannot complete; PM must approve
		String due25HoursAgo = Instant.now().minus(25, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS).toString();
		Map<String, Object> created25h = inTransaction(() -> pms.createTask(
				taskRequest(projectId, "1", null, due25HoursAgo, "Overdue 25h"), manager, "overdue-25h"));
		int task25hId = ((Number) created25h.get("id")).intValue();
		assertEquals(true, completion(pmsDetail(task25hId, developer)).get("managerRequired"));

		Map<String, Object> sub25h = advance(task25hId, "0", "sub-25h", "submit", null, developer);
		assertEquals("LEAD_REVIEW", sub25h.get("stage"));
		assertEquals(true, sub25h.get("managerRequired"));

		Map<String, Object> lead25h = advance(task25hId, "1", "lead-25h", "approve", null, lead);
		assertEquals("MANAGER_REVIEW", lead25h.get("stage"));
		assertEquals("Pending", status(task25hId));
		assertEquals(task25hId, reviewItems(manager).get(0).get("id"));

		Map<String, Object> pm25h = advance(task25hId, "2", "pm-25h", "approve", null, manager);
		assertEquals("COMPLETED", pm25h.get("stage"));
		assertEquals("Completed", status(task25hId));

		// 2) Standalone task with dd-MM-yyyy deadline 5 days ago, already in LEAD_REVIEW when overdue triggers
		String dmyDeadline = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).minusDays(5)
				.format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy"));
		MobileCreateTaskRequest dmyReq = standaloneRequest("1", "2", "Overdue DMY");
		dmyReq.setManagerId("3");
		dmyReq.setEndDate(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).plusDays(5)
				.format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy")));
		Map<String, Object> createdDmy = inTransaction(() -> pms.createTask(dmyReq, manager, "overdue-dmy"));
		int taskDmyId = ((Number) createdDmy.get("id")).intValue();

		assertEquals("LEAD_REVIEW", advance(taskDmyId, "0", "sub-dmy", "submit", null, developer).get("stage"));
		// Deadline passes by > 24h while waiting in LEAD_REVIEW
		inTransaction(() -> {
			DaywiseTask t = sessions.getCurrentSession().get(DaywiseTask.class, taskDmyId);
			t.setEND_DATE(dmyDeadline);
			sessions.getCurrentSession().update(t);
			return null;
		});
		assertEquals(true, completion(pmsDetail(taskDmyId, lead)).get("managerRequired"));

		Map<String, Object> leadDmy = advance(taskDmyId, "1", "lead-dmy", "approve", null, lead);
		assertEquals("MANAGER_REVIEW", leadDmy.get("stage"));
		assertEquals("Pending", status(taskDmyId));

		Map<String, Object> pmDmy = advance(taskDmyId, "2", "pm-dmy", "approve", null, manager);
		assertEquals("COMPLETED", pmDmy.get("stage"));
		assertEquals("Completed", status(taskDmyId));
	}

	private int createTestProject(String teamLeadId) {
		MobileCreateProjectRequest req = new MobileCreateProjectRequest();
		req.setProjectName("Completion Project");
		req.setCustomerName("Acme");
		req.setFunctionName("Engineering");
		req.setResponsibility("Delivery");
		req.setProductSuit("SIEM");
		req.setProductTool("Splunk");
		req.setProjectManagerId("3");
		req.setTeamLeadId(teamLeadId);
		return ((Number) inTransaction(() -> pms.createProject(req, manager)).get("id")).intValue();
	}

	private static MobileCreateTaskRequest taskRequest(int projectId, String assigneeId, String teamLeadId,
			String dueAt, String module) {
		MobileCreateTaskRequest req = new MobileCreateTaskRequest();
		req.setProjectId(projectId);
		req.setAssigneeId(assigneeId);
		req.setTeamLeadId(teamLeadId);
		req.setDueAt(dueAt);
		req.setModule(module);
		return req;
	}

	private static MobileCreateTaskRequest standaloneRequest(String assigneeId, String teamLeadId, String module) {
		MobileCreateTaskRequest req = new MobileCreateTaskRequest();
		req.setCustomer("Acme");
		req.setProductSuit("SIEM");
		req.setProductTool("Splunk");
		req.setAssigneeId(assigneeId);
		req.setTeamLeadId(teamLeadId);
		req.setModule(module);
		return req;
	}

	private Map<String, Object> advance(int id, String revision, String key, String action, String note, MobileUserClaims user) {
		return completion(inTransaction(() -> pms.advanceCompletion(id, revision, key, action, note, user)));
	}

	private Map<String, Object> pmsDetail(int id, MobileUserClaims user) {
		return inTransaction(() -> pms.getTaskDetail(id, user));
	}

	private String status(int id) {
		return jdbc.queryForObject("SELECT STATUS FROM DaywiseTask WHERE SR_NO=?", String.class, id);
	}

	private int logCount(int id) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM Update_Todays_Progress WHERE TASK_ID=?", Integer.class, "FIXTURE-" + id);
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> reviewItems(MobileUserClaims user) {
		return (List<Map<String, Object>>) inTransaction(() -> pms.getCompletionReviews(user, null)).get("items");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> completion(Map<String, Object> task) {
		return (Map<String, Object>) task.get("completion");
	}

	private <T> T inTransaction(Supplier<T> work) {
		return transactions.execute(status -> work.get());
	}

	private static MobileUserClaims user(String username, String name, String company, String role) {
		return new MobileUserClaims(username, name, role, company, company, "", "", "", List.of("Home"));
	}
}
