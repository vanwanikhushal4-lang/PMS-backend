package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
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
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.TaskOverdueDelivery;
import com.velox.itsm.model.Update_Todays_Progress;
import com.velox.itsm.model.loginmaster;

class MobileTaskCompletionTest {
	private final MobileUserClaims developer = user("dev", "Developer", "Alpha", "Developer");
	private final MobileUserClaims lead = user("lead", "Lead", "Alpha", "Team Lead");
	private final MobileUserClaims manager = user("manager", "Manager", "Alpha", "Implementor");
	private final MobileUserClaims outsider = user("lead", "Lead", "Beta", "MD");
	private SessionFactory sessions;
	private TransactionTemplate transactions;
	private JdbcTemplate jdbc;
	private MobileTaskCompletionService approvals;
	private MobilePmsService pms;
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
				TaskOverdueDelivery.class, loginmaster.class);
		sessions = builder.buildSessionFactory();
		HibernateTransactionManager manager = new HibernateTransactionManager(sessions);
		manager.afterPropertiesSet();
		transactions = new TransactionTemplate(manager);
		jdbc = new JdbcTemplate(source);
		approvals = new MobileTaskCompletionService(source, true);
		pms = new MobilePmsService(sessions, approvals);

		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS) VALUES"
				+ " (1,'Alpha','dev','Developer','true'), (2,'Alpha','lead','Lead','true'),"
				+ " (3,'Alpha','manager','Manager','true'), (4,'Beta','lead','Lead','true')");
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
