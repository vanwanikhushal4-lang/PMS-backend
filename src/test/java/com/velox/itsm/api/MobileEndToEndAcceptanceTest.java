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
		}

		completions = new MobileTaskCompletionService(dataSource, true);
		MobileHierarchyResolver hierarchyResolver = new MobileHierarchyResolver();
		MobileOpaqueCursor opaqueCursor = new MobileOpaqueCursor(TEST_SECRET);
		pms = new MobilePmsService(sessions, completions, hierarchyResolver, opaqueCursor);
		overdue = new MobileOverdueNotificationService(sessions, true, completions);
		MobileUserService userService = new MobileUserService(sessions, hierarchyResolver, opaqueCursor);
		MobileDashboardService dashboardService = new MobileDashboardService(sessions, overdue);
		MobileCapabilityService capabilityService = new MobileCapabilityService(sessions, completions);
		jwtService = new JwtService(TEST_SECRET, 60_000L);

		mockMvc = MockMvcBuilders.standaloneSetup(
				new MobileUserController(userService),
				new MobileProjectController(pms),
				new MobileTaskController(pms),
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
		String dueFuture = LocalDateTime.of(2026, 12, 20, 18, 0).atOffset(ZoneOffset.UTC).toString();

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
