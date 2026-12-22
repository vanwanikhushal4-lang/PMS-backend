package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.h2.jdbcx.JdbcDataSource;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.orm.hibernate5.HibernateTransactionManager;
import org.springframework.orm.hibernate5.LocalSessionFactoryBuilder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.MobileDeviceToken;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.MobileProjectStaffingEvent;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.ReviseDateHistory;
import com.velox.itsm.model.TaskOverdueDelivery;
import com.velox.itsm.model.Update_Todays_Progress;
import com.velox.itsm.model.loginmaster;
import com.velox.itsm.model.mail_config;
import com.velox.itsm.model.outage_master;
import com.velox.itsm.model.ticket_assigned;
import com.velox.itsm.model.ticket_tracking;

/**
 * End-to-end acceptance suite across Accounts, Marketing, Sales, Development,
 * and a second company with duplicate display names.
 */
class MobileEndToEndAcceptanceTest {

	private static final String TEST_SECRET = "ZVXmpqcVL998EIBFXxGYtkpSJDFGFFjco12zP3/JotU=";
	private final ObjectMapper objectMapper = new ObjectMapper();

	private SessionFactory sessions;
	private TransactionTemplate transactions;
	private JdbcTemplate jdbc;
	private MobileTaskCompletionService completions;
	private MobileOverdueNotificationService overdue;
	private MobileTaskCompletionReconciliationService reconciliation;
	private MobilePmsService pms;
	private JwtService jwtService;
	private MockMvc mockMvc;

	@BeforeEach
	void setup() throws Exception {
		JdbcDataSource h2 = new JdbcDataSource();
		h2.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
		DataSource dataSource = h2;

		LocalSessionFactoryBuilder builder = new LocalSessionFactoryBuilder(dataSource);
		builder.setProperty("hibernate.dialect", "org.hibernate.dialect.H2Dialect");
		builder.setProperty("hibernate.hbm2ddl.auto", "create-drop");
		builder.addAnnotatedClasses(ProjectData.class, DaywiseTask.class, Update_Todays_Progress.class,
				MobileProjectApiState.class, MobileProjectStaffingEvent.class, MobileTaskApiState.class,
				TaskOverdueDelivery.class, MobileDeviceToken.class, ReviseDateHistory.class,
				mail_config.class, loginmaster.class, outage_master.class, ticket_assigned.class,
				ticket_tracking.class);
		sessions = builder.buildSessionFactory();
		HibernateTransactionManager txManager = new HibernateTransactionManager(sessions);
		txManager.afterPropertiesSet();
		transactions = new TransactionTemplate(txManager);
		jdbc = new JdbcTemplate(dataSource);

		jdbc.execute("CREATE TABLE functionmaster (FUNCTION_NAME VARCHAR(100))");
		jdbc.update("INSERT INTO functionmaster (FUNCTION_NAME) VALUES ('Accounts'), ('Marketing'), ('Sales'), ('Development')");

		try (Connection connection = dataSource.getConnection()) {
			ScriptUtils.executeSqlScript(connection,
					new FileSystemResource("ops/mysql/001-mobile-task-completion.sql"));
			ScriptUtils.executeSqlScript(connection,
					new FileSystemResource("ops/mysql/004-mobile-task-completion-reviewer-fallback.sql"));
		}

		completions = new MobileTaskCompletionService(dataSource, true);
		MobileHierarchyResolver hierarchyResolver = new MobileHierarchyResolver();
		MobileOpaqueCursor opaqueCursor = new MobileOpaqueCursor(TEST_SECRET);
		pms = new MobilePmsService(sessions, completions, hierarchyResolver, opaqueCursor);
		overdue = new MobileOverdueNotificationService(sessions, true, completions);
		reconciliation = new MobileTaskCompletionReconciliationService(sessions, txManager, completions);
		MobileUserService userService = new MobileUserService(sessions, hierarchyResolver, opaqueCursor);
		MobileDashboardService dashboardService = new MobileDashboardService(sessions, overdue);
		MobileCapabilityService capabilityService = new MobileCapabilityService(sessions, completions);
		jwtService = new JwtService(TEST_SECRET, 60_000L);

		mockMvc = MockMvcBuilders.standaloneSetup(
				new MobileAuthController(null, null, jwtService, null, userService, completions, capabilityService),
				new MobileUserController(userService),
				new MobileProjectController(pms),
				new MobileTaskController(pms, reconciliation),
				new MobileDashboardController(dashboardService))
				.setControllerAdvice(new MobileApiExceptionHandler())
				.addInterceptors(new JwtAuthInterceptor(jwtService))
				.build();

		// Company Alpha across Accounts, Marketing, Sales, and Development + duplicate display names ("Priya Nair")
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, DESIGNATION, DEPARTMENT, REPORTING_TO_MANAGER) VALUES"
				// Alpha MD
				+ " (1,'Alpha','md_alpha','Aarav MD','true','MD','Managing Director','Executive',NULL),"
				// Accounts
				+ " (10,'Alpha','pm_acc','Meenakshi PM','true','Project Manager','Project Manager','Accounts','1'),"
				+ " (11,'Alpha','lead_acc','Suresh Lead','true','Team Lead','Team Lead','Accounts','10'),"
				+ " (12,'Alpha','emp_acc1','Anita Accounts','true','User','Accountant','Accounts','11'),"
				+ " (13,'Alpha','emp_acc2','Zero Accounts','true','User','Accountant','Accounts','11'),"
				// Marketing (contains "Priya Nair" id 22)
				+ " (20,'Alpha','pm_mkt','Aarohi PM','true','Project Manager','Project Manager','Marketing','1'),"
				+ " (21,'Alpha','lead_mkt','Sana Lead','true','Team Lead','Team Lead','Marketing','20'),"
				+ " (22,'Alpha','emp_mkt1','Priya Nair','true','Developer','Marketing Analyst','Marketing','21'),"
				+ " (23,'Alpha','emp_mkt2','Zero Marketing','true','User','Marketing Analyst','Marketing','21'),"
				// Sales (contains duplicate display name "Priya Nair" id 32)
				+ " (30,'Alpha','pm_sales','Vikram PM','true','Project Manager','Project Manager','Sales','1'),"
				+ " (31,'Alpha','lead_sales','Karan Lead','true','Team Lead','Team Lead','Sales','30'),"
				+ " (32,'Alpha','emp_sales1','Priya Nair','true','User','Sales Executive','Sales','31'),"
				+ " (33,'Alpha','emp_sales2','Zero Sales','true','User','Sales Executive','Sales','31'),"
				// Development
				+ " (40,'Alpha','pm_dev','Rohan PM','true','Project Manager','Project Manager','Development','1'),"
				+ " (41,'Alpha','lead_dev','Deepak Lead','true','Team Lead','Team Lead','Development','40'),"
				+ " (42,'Alpha','emp_dev1','Kavya Dev','true','Developer','Software Engineer','Development','41'),"
				+ " (43,'Alpha','emp_dev2','Zero Dev','true','Developer','Software Engineer','Development','41'),"
				// Company Beta with duplicated display names ("Aarav MD", "Priya Nair")
				+ " (90,'Beta','md_beta','Aarav MD','true','MD','Managing Director','Executive',NULL),"
				+ " (91,'Beta','emp_beta','Priya Nair','true','Developer','Analyst','Marketing','90')");
	}

	@AfterEach
	void tearDown() {
		if (sessions != null) {
			sessions.close();
		}
	}

	@Test
	void multiDepartmentWorkflowDuplicateNamesScopeOverdueEscalationAndCompletionEndToEnd() throws Exception {
		String mdAlphaToken = token("md_alpha", "Aarav MD", "MD", "Alpha", "Executive", List.of("Home", "PMS"));
		String mdBetaToken = token("md_beta", "Aarav MD", "MD", "Beta", "Executive", List.of("Home", "PMS"));

		// Exercise the full lifecycle for Accounts, Marketing, Sales, and Development
		int mktTaskId = runDepartmentFlow(
				mdAlphaToken, mdBetaToken,
				"Marketing", 20, "pm_mkt", "Aarohi PM",
				21, "lead_mkt", "Sana Lead",
				22, "emp_mkt1", "Priya Nair", "Developer",
				23, "emp_mkt2", "Zero Marketing", "User",
				32); // wrong-team employee (duplicate name in Sales)

		runDepartmentFlow(
				mdAlphaToken, mdBetaToken,
				"Accounts", 10, "pm_acc", "Meenakshi PM",
				11, "lead_acc", "Suresh Lead",
				12, "emp_acc1", "Anita Accounts", "User",
				13, "emp_acc2", "Zero Accounts", "User",
				22);

		runDepartmentFlow(
				mdAlphaToken, mdBetaToken,
				"Sales", 30, "pm_sales", "Vikram PM",
				31, "lead_sales", "Karan Lead",
				32, "emp_sales1", "Priya Nair", "User",
				33, "emp_sales2", "Zero Sales", "User",
				42);

		runDepartmentFlow(
				mdAlphaToken, mdBetaToken,
				"Development", 40, "pm_dev", "Rohan PM",
				41, "lead_dev", "Deepak Lead",
				42, "emp_dev1", "Kavya Dev", "Developer",
				43, "emp_dev2", "Zero Dev", "Developer",
				12);

		// Advance controlled clock across deadline, +24h, +48h, +72h on Marketing task
		LocalDateTime dueUtc = LocalDateTime.of(2026, 12, 10, 10, 0, 0);
		transactions.execute(status -> {
			DaywiseTask task = sessions.getCurrentSession().get(DaywiseTask.class, mktTaskId);
			task.setEND_DATE(dueUtc.atOffset(ZoneOffset.UTC).toString());
			sessions.getCurrentSession().update(task);
			return null;
		});

		String empMktToken = token("emp_mkt1", "Priya Nair", "Developer", "Alpha", "Marketing", List.of("Home"));
		String leadMktToken = token("lead_mkt", "Sana Lead", "Team Lead", "Alpha", "Marketing", List.of("Home", "PMS"));
		String pmMktToken = token("pm_mkt", "Aarohi PM", "Project Manager", "Alpha", "Marketing", List.of("Home", "PMS"));

		scanAt(dueUtc.plusHours(1));
		scanAt(dueUtc.plusHours(24));
		scanAt(dueUtc.plusHours(48));
		scanAt(dueUtc.plusHours(72));
		// Replay scanner: no duplicate events
		scanAt(dueUtc.plusHours(72));

		transactions.execute(status -> {
			try {
				mockMvc.perform(get("/api/mobile/notifications").header("Authorization", empMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.notifications[0].type").value("TASK_OVERDUE"))
						.andExpect(jsonPath("$.notifications[0].stage").value("ASSIGNEE"))
						.andExpect(jsonPath("$.notifications[0].taskId").value(mktTaskId));

				mockMvc.perform(get("/api/mobile/notifications").header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.notifications[0].type").value("TASK_OVERDUE_ESCALATION"))
						.andExpect(jsonPath("$.notifications[0].stage").value("TEAM_LEAD"))
						.andExpect(jsonPath("$.notifications[0].taskId").value(mktTaskId));

				mockMvc.perform(get("/api/mobile/notifications").header("Authorization", pmMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.notifications[0].type").value("TASK_OVERDUE_ESCALATION"))
						.andExpect(jsonPath("$.notifications[0].stage").value("PROJECT_MANAGER"))
						.andExpect(jsonPath("$.notifications[0].taskId").value(mktTaskId));

				mockMvc.perform(get("/api/mobile/notifications").header("Authorization", mdAlphaToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.notifications[0].type").value("TASK_OVERDUE_ESCALATION"))
						.andExpect(jsonPath("$.notifications[0].stage").value("MD"))
						.andExpect(jsonPath("$.notifications[0].taskId").value(mktTaskId));

				// Cross-company Beta MD receives zero Alpha events and is denied direct task link
				mockMvc.perform(get("/api/mobile/notifications").header("Authorization", mdBetaToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.count").value(0));

				mockMvc.perform(get("/api/mobile/tasks/" + mktTaskId).header("Authorization", mdBetaToken))
						.andExpect(status().isForbidden());
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@Test
	void escalatedTaskCompletionContractAcrossAllRolesAndRepairPaths() throws Exception {
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, DESIGNATION, DEPARTMENT, REPORTING_TO_MANAGER) VALUES"
				+ " (2,'Alpha','admin_alpha','Alpha Admin','true','Admin','Admin','IT',NULL),"
				+ " (44,'Alpha','rm_dev','Ramesh RM','true','Manager','Engineering Manager','Development','41'),"
				+ " (45,'Alpha','emp_dev_rm','Sonia RMDev','true','Developer','Software Engineer','Development','44')");

		String adminToken = token("admin_alpha", "Alpha Admin", "Admin", "Alpha", "IT", List.of("Home", "Admin"));
		String mdAlphaToken = token("md_alpha", "Aarav MD", "MD", "Alpha", "Executive", List.of("Home", "PMS"));
		String mdBetaToken = token("md_beta", "Aarav MD", "MD", "Beta", "Executive", List.of("Home", "PMS"));
		String pmMktToken = token("pm_mkt", "Aarohi PM", "Project Manager", "Alpha", "Marketing", List.of("Home", "PMS"));
		String leadMktToken = token("lead_mkt", "Sana Lead", "Team Lead", "Alpha", "Marketing", List.of("Home", "PMS"));
		String empMktToken = token("emp_mkt1", "Priya Nair", "Developer", "Alpha", "Marketing", List.of("Home"));
		String pmDevToken = token("pm_dev", "Rohan PM", "Project Manager", "Alpha", "Development", List.of("Home", "PMS"));
		String leadDevToken = token("lead_dev", "Deepak Lead", "Team Lead", "Alpha", "Development", List.of("Home", "PMS"));
		String rmDevToken = token("rm_dev", "Ramesh RM", "Manager", "Alpha", "Development", List.of("Home", "PMS"));
		String empDevRmToken = token("emp_dev_rm", "Sonia RMDev", "Developer", "Alpha", "Development", List.of("Home"));

		String duePast = LocalDateTime.of(2026, 12, 10, 10, 0, 0).atOffset(ZoneOffset.UTC).toString();
		String dueFuture = LocalDateTime.of(2026, 12, 30, 10, 0, 0).atOffset(ZoneOffset.UTC).toString();

		int[] ids = new int[4];
		transactions.execute(status -> {
			try {
				// Case 1 project: Marketing (emp_mkt1=22 reports to lead_mkt=21; fallback PM is pm_mkt=20)
				String mktProjBody = mockMvc.perform(post("/api/mobile/projects")
						.header("Authorization", mdAlphaToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectName\":\"Mkt Escalation\",\"customerName\":\"Acme\",\"functionName\":\"Marketing\","
								+ "\"responsibility\":\"Marketing Lead\",\"productSuit\":\"SIEM\",\"productTool\":\"Splunk\","
								+ "\"projectManagerId\":\"20\",\"teamLeadId\":\"21\"}"))
						.andExpect(status().isCreated())
						.andReturn().getResponse().getContentAsString();
				int mktProjId = ((Number) objectMapper.readValue(mktProjBody, Map.class).get("id")).intValue();
				ids[0] = mktProjId;

				String mktTaskBody = mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", leadMktToken)
						.header("Idempotency-Key", "contract-mkt-1")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectId\":" + mktProjId + ",\"assigneeId\":\"22\",\"dueAt\":\"" + duePast
								+ "\",\"module\":\"Mkt Overdue Task\"}"))
						.andExpect(status().isCreated())
						.andReturn().getResponse().getContentAsString();
				ids[1] = ((Number) objectMapper.readValue(mktTaskBody, Map.class).get("id")).intValue();

				// Case 2 project: Development (emp_dev_rm=45 reports to rm_dev=44; lead_dev=41; pm_dev=40)
				String devProjBody = mockMvc.perform(post("/api/mobile/projects")
						.header("Authorization", mdAlphaToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectName\":\"Dev RM Priority\",\"customerName\":\"Acme\",\"functionName\":\"Development\","
								+ "\"responsibility\":\"Dev Lead\",\"productSuit\":\"EDR\",\"productTool\":\"CrowdStrike\","
								+ "\"projectManagerId\":\"40\",\"teamLeadId\":\"41\"}"))
						.andExpect(status().isCreated())
						.andReturn().getResponse().getContentAsString();
				int devProjId = ((Number) objectMapper.readValue(devProjBody, Map.class).get("id")).intValue();

				String devTaskBody = mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", pmDevToken)
						.header("Idempotency-Key", "contract-dev-1")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectId\":" + devProjId + ",\"assigneeId\":\"45\",\"dueAt\":\"" + duePast
								+ "\",\"module\":\"Dev Distinct RM Task\"}"))
						.andExpect(status().isCreated())
						.andReturn().getResponse().getContentAsString();
				ids[2] = ((Number) objectMapper.readValue(devTaskBody, Map.class).get("id")).intValue();

				// Case 3: Ordinary non-escalated task (future deadline)
				String ordTaskBody = mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", leadMktToken)
						.header("Idempotency-Key", "contract-ord-1")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectId\":" + mktProjId + ",\"assigneeId\":\"22\",\"dueAt\":\"" + dueFuture
								+ "\",\"module\":\"Ordinary Task\"}"))
						.andExpect(status().isCreated())
						.andReturn().getResponse().getContentAsString();
				ids[3] = ((Number) objectMapper.readValue(ordTaskBody, Map.class).get("id")).intValue();
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});

		int mktProjId = ids[0];
		int mktTaskId = ids[1];
		int devRmTaskId = ids[2];
		int ordinaryTaskId = ids[3];

		// Trigger day-3 MD escalation on overdue tasks
		scanAt(LocalDateTime.of(2026, 12, 13, 12, 0, 0));

		// Case 1 HTTP Contract: employee reports to Lead -> fallback PM (pm_mkt)
		transactions.execute(status -> {
			try {
				mockMvc.perform(get("/api/mobile/auth/me").header("Authorization", pmMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.permissions[?(@ == 'tasks.completion.review')]").isNotEmpty());

				mockMvc.perform(get("/api/mobile/tasks/" + mktTaskId).header("Authorization", empMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.id").value(mktTaskId))
						.andExpect(jsonPath("$.projectId").value(mktProjId))
						.andExpect(jsonPath("$.project.id").value(mktProjId))
						.andExpect(jsonPath("$.completion.managerRequired").value(true))
						.andExpect(jsonPath("$.completion.canSubmit").value(true));

				mockMvc.perform(get("/api/mobile/tasks/assigned-to-me").header("Authorization", empMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$[?(@.id == " + mktTaskId + ")].completion.managerRequired").value(true))
						.andExpect(jsonPath("$[?(@.id == " + mktTaskId + ")].completion.canSubmit").value(true));

				mockMvc.perform(post("/api/mobile/tasks/" + mktTaskId + "/completion/submit")
						.header("Authorization", empMktToken)
						.header("Idempotency-Key", "c1-sub")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"0\"}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.completion.stage").value("LEAD_REVIEW"));

				mockMvc.perform(get("/api/mobile/tasks/completion-reviews").header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items[?(@.id == " + mktTaskId + ")].completion.stage").value("LEAD_REVIEW"));

				// Lead advances to MANAGER_REVIEW; task stays active and excluded from /completed
				mockMvc.perform(post("/api/mobile/tasks/" + mktTaskId + "/completion/decision")
						.header("Authorization", leadMktToken)
						.header("Idempotency-Key", "c1-lead")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"1\",\"decision\":\"approve\"}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.completion.stage").value("MANAGER_REVIEW"));

				mockMvc.perform(get("/api/mobile/tasks/completed").header("Authorization", empMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$[?(@.id == " + mktTaskId + ")]").isEmpty());

				// Fallback PM sees queue with 200 and closes task; stale revision is 409; replay returns original receipt
				mockMvc.perform(get("/api/mobile/tasks/completion-reviews").header("Authorization", pmMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items[?(@.id == " + mktTaskId + ")].completion.stage").value("MANAGER_REVIEW"));

				mockMvc.perform(post("/api/mobile/tasks/" + mktTaskId + "/completion/decision")
						.header("Authorization", pmMktToken)
						.header("Idempotency-Key", "c1-pm-stale")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"1\",\"decision\":\"approve\"}"))
						.andExpect(status().isConflict());

				mockMvc.perform(post("/api/mobile/tasks/" + mktTaskId + "/completion/decision")
						.header("Authorization", pmMktToken)
						.header("Idempotency-Key", "c1-pm-ok")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"2\",\"decision\":\"approve\"}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.completion.stage").value("COMPLETED"));

				mockMvc.perform(post("/api/mobile/tasks/" + mktTaskId + "/completion/decision")
						.header("Authorization", pmMktToken)
						.header("Idempotency-Key", "c1-pm-ok")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"2\",\"decision\":\"approve\"}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.completion.stage").value("COMPLETED"));

				mockMvc.perform(get("/api/mobile/tasks/completed").header("Authorization", empMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$[?(@.id == " + mktTaskId + ")].status").value("Completed"));

				// Case 2 HTTP Contract: distinct Reporting Manager gets second review; unrelated PM (pm_dev) does not
				mockMvc.perform(get("/api/mobile/auth/me").header("Authorization", rmDevToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.permissions[?(@ == 'tasks.completion.review')]").isNotEmpty());
				mockMvc.perform(get("/api/mobile/auth/me").header("Authorization", pmDevToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.permissions[?(@ == 'tasks.completion.review')]").isEmpty());

				mockMvc.perform(post("/api/mobile/tasks/" + devRmTaskId + "/completion/submit")
						.header("Authorization", empDevRmToken)
						.header("Idempotency-Key", "c2-sub")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"0\"}"))
						.andExpect(status().isOk());
				mockMvc.perform(post("/api/mobile/tasks/" + devRmTaskId + "/completion/decision")
						.header("Authorization", leadDevToken)
						.header("Idempotency-Key", "c2-lead")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"1\",\"decision\":\"approve\"}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.completion.stage").value("MANAGER_REVIEW"));

				// Unrelated PM, assignee, and Beta MD cannot approve MANAGER_REVIEW
				mockMvc.perform(get("/api/mobile/tasks/completion-reviews").header("Authorization", pmDevToken))
						.andExpect(status().isForbidden());
				mockMvc.perform(post("/api/mobile/tasks/" + devRmTaskId + "/completion/decision")
						.header("Authorization", pmDevToken)
						.header("Idempotency-Key", "c2-pm-denied")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"2\",\"decision\":\"approve\"}"))
						.andExpect(status().isForbidden());
				mockMvc.perform(post("/api/mobile/tasks/" + devRmTaskId + "/completion/decision")
						.header("Authorization", empDevRmToken)
						.header("Idempotency-Key", "c2-emp-denied")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"2\",\"decision\":\"approve\"}"))
						.andExpect(status().isForbidden());
				mockMvc.perform(post("/api/mobile/tasks/" + devRmTaskId + "/completion/decision")
						.header("Authorization", mdBetaToken)
						.header("Idempotency-Key", "c2-beta-denied")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"2\",\"decision\":\"approve\"}"))
						.andExpect(status().isForbidden());

				mockMvc.perform(get("/api/mobile/tasks/completion-reviews").header("Authorization", rmDevToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items[?(@.id == " + devRmTaskId + ")].completion.stage").value("MANAGER_REVIEW"));
				mockMvc.perform(post("/api/mobile/tasks/" + devRmTaskId + "/completion/decision")
						.header("Authorization", rmDevToken)
						.header("Idempotency-Key", "c2-rm-ok")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"2\",\"decision\":\"approve\"}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.completion.stage").value("COMPLETED"));

				// Case 3 HTTP Contract: Ordinary task -> return with reason -> resubmit -> Lead approval completes
				mockMvc.perform(post("/api/mobile/tasks/" + ordinaryTaskId + "/completion/submit")
						.header("Authorization", empMktToken)
						.header("Idempotency-Key", "c3-sub1")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"0\"}"))
						.andExpect(status().isOk());
				mockMvc.perform(post("/api/mobile/tasks/" + ordinaryTaskId + "/completion/decision")
						.header("Authorization", leadMktToken)
						.header("Idempotency-Key", "c3-ret")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"1\",\"decision\":\"return\",\"note\":\"Missing attachment\"}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.completion.stage").value("CHANGES_REQUESTED"))
						.andExpect(jsonPath("$.completion.returned.note").value("Missing attachment"));
				mockMvc.perform(get("/api/mobile/tasks/" + ordinaryTaskId).header("Authorization", empMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.completion.canSubmit").value(true));
				mockMvc.perform(post("/api/mobile/tasks/" + ordinaryTaskId + "/completion/submit")
						.header("Authorization", empMktToken)
						.header("Idempotency-Key", "c3-sub2")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"2\"}"))
						.andExpect(status().isOk());
				mockMvc.perform(post("/api/mobile/tasks/" + ordinaryTaskId + "/completion/decision")
						.header("Authorization", leadMktToken)
						.header("Idempotency-Key", "c3-lead-ok")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"3\",\"decision\":\"approve\"}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.completion.stage").value("COMPLETED"));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});

		// Case 4 HTTP Contract: Already-enrolled escalated open task missing manager_id -> dryRun, repair, idempotent re-run
		transactions.execute(status -> {
			DaywiseTask legacyEsc = new DaywiseTask();
			legacyEsc.setSR_NO(900);
			legacyEsc.setTask_ID("LEG-900");
			legacyEsc.setPROJECT_ID(mktProjId);
			legacyEsc.setSTATUS("Pending");
			legacyEsc.setDEVELOPER_NAME("Priya Nair");
			legacyEsc.setTEAM_LEADER("Sana Lead");
			legacyEsc.setASSIGNBY("Aarohi PM");
			sessions.getCurrentSession().save(legacyEsc);

			MobileTaskApiState legState = new MobileTaskApiState();
			legState.setTaskSrNo(900);
			legState.setCompany("Alpha");
			legState.setActorLoginId(20);
			legState.setAssigneeLoginId(22);
			legState.setRevision(1L);
			legState.setCreatedAt(LocalDateTime.now());
			legState.setUpdatedAt(LocalDateTime.now());
			sessions.getCurrentSession().save(legState);
			return null;
		});
		jdbc.update("INSERT INTO mobile_task_completion"
				+ " (task_id, company_name, assignee_id, lead_id, manager_id, assigner_id, admin_escalated_at, stage, revision, attempt, manager_required)"
				+ " VALUES (900,'Alpha',22,21,NULL,20,'2026-12-13T12:00:00Z','OPEN',0,0,FALSE)");

		mockMvc.perform(post("/api/mobile/tasks/completion-repair")
				.header("Authorization", adminToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"dryRun\":true,\"taskIds\":[900]}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.dryRun").value(true))
				.andExpect(jsonPath("$.wouldRepairCount").value(1))
				.andExpect(jsonPath("$.items[0].taskId").value(900))
				.andExpect(jsonPath("$.items[0].currentStage").value("OPEN"))
				.andExpect(jsonPath("$.items[0].proposedReviewer").value(20));

		mockMvc.perform(post("/api/mobile/tasks/completion-repair")
				.header("Authorization", adminToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"dryRun\":false,\"taskIds\":[900]}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.repairedCount").value(1))
				.andExpect(jsonPath("$.repairedTaskIds[0]").value(900));

		mockMvc.perform(post("/api/mobile/tasks/completion-repair")
				.header("Authorization", adminToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"dryRun\":false,\"taskIds\":[900]}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.repairedCount").value(0))
				.andExpect(jsonPath("$.reusedCount").value(1));

		transactions.execute(status -> {
			try {
				mockMvc.perform(get("/api/mobile/tasks/900").header("Authorization", empMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.completion.canSubmit").value(true));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@SuppressWarnings("unchecked")
	private int runDepartmentFlow(
			String mdAlphaToken, String mdBetaToken,
			String dept,
			int pmId, String pmUser, String pmName,
			int leadId, String leadUser, String leadName,
			int assigneeId, String assigneeUser, String assigneeName, String assigneeRole,
			int zeroTeammateId, String zeroTeammateUser, String zeroTeammateName, String zeroTeammateRole,
			int wrongTeamEmployeeId) throws Exception {
		String pmToken = token(pmUser, pmName, "Project Manager", "Alpha", dept, List.of("Home", "PMS"));
		String leadToken = token(leadUser, leadName, "Team Lead", "Alpha", dept, List.of("Home", "PMS"));
		String empToken = token(assigneeUser, assigneeName, assigneeRole, "Alpha", dept, List.of("Home"));
		String teammateToken = token(zeroTeammateUser, zeroTeammateName, zeroTeammateRole, "Alpha", dept, List.of("Home"));

		final int[] resultIds = new int[2];
		String dueFuture = LocalDateTime.now(ZoneOffset.UTC).plusDays(7).withNano(0).atOffset(ZoneOffset.UTC).toString();

		transactions.execute(status -> {
			try {
				// 1) MD selects PM from staffing-options and creates project without Team Lead
				mockMvc.perform(get("/api/mobile/projects/staffing-options")
						.param("role", "manager")
						.param("q", pmName)
						.header("Authorization", mdAlphaToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items[0].id").value(pmId));

				String projBody = mockMvc.perform(post("/api/mobile/projects")
						.header("Authorization", mdAlphaToken)
						.header("Idempotency-Key", "e2e-proj-" + dept)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectName\":\"" + dept + " Initiative\",\"customerName\":\"Acme\","
								+ "\"functionName\":\"" + dept + "\",\"responsibility\":\"" + dept + " Lead\","
								+ "\"productSuit\":\"Core\",\"productTool\":\"" + dept + "App\","
								+ "\"projectManagerId\":\"" + pmId + "\"}"))
						.andExpect(status().isCreated())
						.andExpect(jsonPath("$.projectManagerId").value(pmId))
						.andReturn().getResponse().getContentAsString();
				int projectId = ((Number) objectMapper.readValue(projBody, Map.class).get("id")).intValue();
				resultIds[0] = projectId;

				// 2) PM opens project, inspects staffing-options?role=lead, sets Team Lead
				mockMvc.perform(get("/api/mobile/projects/" + projectId)
						.header("Authorization", pmToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data.staffing.canSetTeamLead").value(true));

				mockMvc.perform(get("/api/mobile/projects/staffing-options")
						.param("role", "lead")
						.param("projectId", String.valueOf(projectId))
						.param("q", leadName)
						.header("Authorization", pmToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items[0].id").value(leadId));

				mockMvc.perform(patch("/api/mobile/projects/" + projectId + "/staffing")
						.header("Authorization", pmToken)
						.header("Idempotency-Key", "e2e-staff-" + dept)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"teamLeadId\":\"" + leadId + "\",\"revision\":1}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.staffing.teamLead.id").value(leadId))
						.andExpect(jsonPath("$.staffing.revision").value(2));

				// 3) Team Lead loads scoped assign-options and assigns task to assigneeId (rejects wrong-team employee)
				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "project")
						.param("projectId", String.valueOf(projectId))
						.header("Authorization", leadToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("project"))
						.andExpect(jsonPath("$.projectId").value(projectId))
						.andExpect(jsonPath("$.items[0].id").value(assigneeId));

				mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", leadToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectId\":" + projectId + ",\"assigneeId\":\"" + wrongTeamEmployeeId
								+ "\",\"dueAt\":\"" + dueFuture + "\",\"module\":\"Blocked cross-team\"}"))
						.andExpect(status().isForbidden());

				String taskBody = mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", leadToken)
						.header("Idempotency-Key", "e2e-task-" + dept)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectId\":" + projectId + ",\"assigneeId\":\"" + assigneeId
								+ "\",\"dueAt\":\"" + dueFuture + "\",\"module\":\"" + dept + " deliverable\"}"))
						.andExpect(status().isCreated())
						.andExpect(jsonPath("$.projectId").value(projectId))
						.andExpect(jsonPath("$.assigneeId").value(assigneeId))
						.andExpect(jsonPath("$.functionName").value(dept))
						.andExpect(jsonPath("$.responsibility").value(dept + " Lead"))
						.andReturn().getResponse().getContentAsString();
				int taskId = ((Number) objectMapper.readValue(taskBody, Map.class).get("id")).intValue();
				resultIds[1] = taskId;

				// 4) Supervisors see task preview under assignee and 0 tasks for zero-task teammate
				for (String supToken : List.of(mdAlphaToken, pmToken, leadToken)) {
					mockMvc.perform(get("/api/mobile/projects/" + projectId + "/team")
							.header("Authorization", supToken))
							.andExpect(status().isOk())
							.andExpect(jsonPath("$.projectId").value(projectId))
							.andExpect(jsonPath("$.total").value(3))
							.andExpect(jsonPath("$.items[1].id").value(assigneeId))
							.andExpect(jsonPath("$.items[1].tasks.open").value(1))
							.andExpect(jsonPath("$.items[1].tasks.previews[0].id").value(taskId))
							.andExpect(jsonPath("$.items[1].tasks.previews[0].title").value(dept + " deliverable"))
							.andExpect(jsonPath("$.items[2].id").value(zeroTeammateId))
							.andExpect(jsonPath("$.items[2].tasks.open").value(0));

					mockMvc.perform(get("/api/mobile/projects/" + projectId + "/tasks")
							.param("assigneeId", String.valueOf(assigneeId))
							.header("Authorization", supToken))
							.andExpect(status().isOk())
							.andExpect(jsonPath("$.assigneeId").value(assigneeId))
							.andExpect(jsonPath("$.items.length()").value(1))
							.andExpect(jsonPath("$.items[0].id").value(taskId))
							.andExpect(jsonPath("$.items[0].assigneeId").value(assigneeId));
				}

				// 5) Assignee sees task in To me, sees team in My work -> Team; teammate sees roster but peer task stays hidden
				mockMvc.perform(get("/api/mobile/tasks/assigned-to-me").header("Authorization", empToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$[?(@.id == " + taskId + ")].assigneeId").value(assigneeId));

				mockMvc.perform(get("/api/mobile/users/me/team").header("Authorization", empToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("team"))
						.andExpect(jsonPath("$.total").value(2));

				mockMvc.perform(get("/api/mobile/tasks/" + taskId).header("Authorization", teammateToken))
						.andExpect(status().isForbidden());

				// Cross-company Beta MD cannot read Alpha project or task
				mockMvc.perform(get("/api/mobile/projects/" + projectId + "/team").header("Authorization", mdBetaToken))
						.andExpect(status().isForbidden());

				// 6) Assignee submits for completion and Team Lead approves -> Completed (in a separate follow-up task!)
				String submitTaskBody = mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", leadToken)
						.header("Idempotency-Key", "e2e-complete-" + dept)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectId\":" + projectId + ",\"assigneeId\":\"" + assigneeId
								+ "\",\"dueAt\":\"" + dueFuture + "\",\"module\":\"" + dept + " completion\"}"))
						.andExpect(status().isCreated())
						.andReturn().getResponse().getContentAsString();
				int compTaskId = ((Number) objectMapper.readValue(submitTaskBody, Map.class).get("id")).intValue();

				mockMvc.perform(post("/api/mobile/tasks/" + compTaskId + "/completion/submit")
						.header("Authorization", empToken)
						.header("Idempotency-Key", "e2e-sub-" + dept)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"0\"}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.completion.stage").value("LEAD_REVIEW"));

				mockMvc.perform(post("/api/mobile/tasks/" + compTaskId + "/completion/decision")
						.header("Authorization", leadToken)
						.header("Idempotency-Key", "e2e-app-" + dept)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"revision\":\"1\",\"decision\":\"approve\"}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.completion.stage").value("COMPLETED"));

				mockMvc.perform(get("/api/mobile/tasks/completed").header("Authorization", empToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$[?(@.id == " + compTaskId + ")].status").value("Completed"));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});

		assertNotNull(resultIds[0]);
		assertTrue(resultIds[1] > 0);
		return resultIds[1];
	}

	private void scanAt(LocalDateTime nowUtc) {
		transactions.execute(status -> {
			overdue.scanOverdueTasks(nowUtc);
			return null;
		});
	}

	private String token(String username, String fullname, String role, String company,
			String dept, List<String> perms) {
		return "Bearer " + jwtService.generateToken(new MobileUserClaims(
				username, fullname, role, company, company.toLowerCase(), role, "HQ", dept, dept, perms));
	}
}
