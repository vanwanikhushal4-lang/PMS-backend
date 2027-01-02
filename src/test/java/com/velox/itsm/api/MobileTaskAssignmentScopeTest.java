package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.h2.jdbcx.JdbcDataSource;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.hibernate5.HibernateTransactionManager;
import org.springframework.orm.hibernate5.LocalSessionFactoryBuilder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.Update_Todays_Progress;
import com.velox.itsm.model.loginmaster;

class MobileTaskAssignmentScopeTest {

	private static final String TEST_SECRET = "ZVXmpqcVL998EIBFXxGYtkpSJDFGFFjco12zP3/JotU=";
	private final ObjectMapper objectMapper = new ObjectMapper();

	private SessionFactory sessions;
	private TransactionTemplate transactions;
	private JdbcTemplate jdbc;
	private MobilePmsService pms;
	private JwtService jwtService;
	private MockMvc mockMvc;

	@BeforeEach
	void setup() {
		JdbcDataSource h2 = new JdbcDataSource();
		h2.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
		DataSource dataSource = h2;

		LocalSessionFactoryBuilder builder = new LocalSessionFactoryBuilder(dataSource);
		builder.setProperty("hibernate.dialect", "org.hibernate.dialect.H2Dialect");
		builder.setProperty("hibernate.hbm2ddl.auto", "create-drop");
		builder.addAnnotatedClasses(ProjectData.class, DaywiseTask.class, Update_Todays_Progress.class,
				MobileProjectApiState.class, MobileTaskApiState.class, loginmaster.class);
		sessions = builder.buildSessionFactory();
		HibernateTransactionManager txManager = new HibernateTransactionManager(sessions);
		txManager.afterPropertiesSet();
		transactions = new TransactionTemplate(txManager);
		jdbc = new JdbcTemplate(dataSource);

		jdbc.execute("CREATE TABLE functionmaster (FUNCTION_NAME VARCHAR(100))");
		jdbc.update("INSERT INTO functionmaster (FUNCTION_NAME) VALUES ('Marketing'), ('Sales')");

		MobileTaskCompletionService completions = new MobileTaskCompletionService(dataSource, false);
		MobileHierarchyResolver hierarchyResolver = new MobileHierarchyResolver();
		MobileOpaqueCursor opaqueCursor = new MobileOpaqueCursor(TEST_SECRET);
		pms = new MobilePmsService(sessions, completions, hierarchyResolver, opaqueCursor);
		jwtService = new JwtService(TEST_SECRET, 60_000L);

		mockMvc = MockMvcBuilders.standaloneSetup(new MobileTaskController(pms))
				.setControllerAdvice(new MobileApiExceptionHandler())
				.addInterceptors(new JwtAuthInterceptor(jwtService))
				.build();

		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, DESIGNATION, DEPARTMENT, REPORTING_TO_MANAGER) VALUES"
				+ " (1,'Alpha','md1','Aarav MD','true','MD','MD','Executive',NULL),"
				+ " (17,'Alpha','pm_mkt','Aarohi Patel','true','Project Manager','Project Manager','Marketing','1'),"
				+ " (21,'Alpha','lead_mkt','Sana Roy','true','Team Lead','Team Lead','Marketing','17'),"
				+ " (42,'Alpha','dev_mkt1','Ravi Shah','true','Developer','Analyst','Marketing','21'),"
				+ " (43,'Alpha','dev_mkt2','Neha Verma','true','User','Analyst','Marketing','21'),"
				+ " (50,'Alpha','pm_sales','Vikram Sales','true','Project Manager','Project Manager','Sales','1'),"
				+ " (60,'Alpha','lead_sales','Karan Sales','true','Team Lead','Team Lead','Sales','50'),"
				+ " (61,'Alpha','dev_sales','Meera Sales','true','User','Executive','Sales','60'),"
				+ " (99,'Beta','md_beta','Beta MD','true','MD','MD','Executive',NULL)");

		transactions.execute(status -> {
			Session s = sessions.getCurrentSession();
			ProjectData pd84 = new ProjectData();
			pd84.setSR_NO(84);
			pd84.setTask_ID("Acme-84");
			pd84.setPROJECTNAME("Marketing Launch");
			pd84.setCUSTOMERNAME("Acme");
			pd84.setFUNCTION_NAME("Marketing");
			pd84.setRESPONSIBILITY("Campaign Owner");
			pd84.setPRODUCTSUIT("Suite");
			pd84.setPRODUCTTOOL("Campaign");
			pd84.setSUBMITTEDBY("Aarohi Patel");
			s.save(pd84);

			MobileProjectApiState ps84 = new MobileProjectApiState();
			ps84.setProjectSrNo(84);
			ps84.setCompany("Alpha");
			ps84.setActorLoginId(1);
			ps84.setProjectManagerLoginId(17);
			ps84.setTeamLeadLoginId(21);
			ps84.setRevision(1L);
			ps84.setCreatedAt(LocalDateTime.now());
			ps84.setUpdatedAt(LocalDateTime.now());
			s.save(ps84);

			ProjectData pd85 = new ProjectData();
			pd85.setSR_NO(85);
			pd85.setTask_ID("Acme-85");
			pd85.setPROJECTNAME("Sales Push");
			pd85.setCUSTOMERNAME("Acme");
			pd85.setFUNCTION_NAME("Sales");
			pd85.setRESPONSIBILITY("Account Rep");
			pd85.setPRODUCTSUIT("Suite");
			pd85.setPRODUCTTOOL("CRM");
			pd85.setSUBMITTEDBY("Vikram Sales");
			s.save(pd85);

			MobileProjectApiState ps85 = new MobileProjectApiState();
			ps85.setProjectSrNo(85);
			ps85.setCompany("Alpha");
			ps85.setActorLoginId(1);
			ps85.setProjectManagerLoginId(50);
			ps85.setTeamLeadLoginId(60);
			ps85.setRevision(1L);
			ps85.setCreatedAt(LocalDateTime.now());
			ps85.setUpdatedAt(LocalDateTime.now());
			s.save(ps85);
			return null;
		});
	}

	@AfterEach
	void tearDown() {
		if (sessions != null) {
			sessions.close();
		}
	}

	@Test
	@SuppressWarnings("unchecked")
	void scopedAndLegacyAssignOptionsEnforceProjectTeamBoundaryAndCursorBinding() throws Exception {
		String leadMktToken = token("lead_mkt", "Sana Roy", "Team Lead", "Alpha", "Marketing");
		String salesLeadToken = token("lead_sales", "Karan Sales", "Team Lead", "Alpha", "Sales");
		String devMktToken = token("dev_mkt1", "Ravi Shah", "Developer", "Alpha", "Marketing");

		transactions.execute(status -> {
			try {
				// Scoped project chooser returns only Marketing team members (42, 43) with teamLead & manager labels
				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "project")
						.param("projectId", "84")
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("project"))
						.andExpect(jsonPath("$.projectId").value(84))
						.andExpect(jsonPath("$.items.length()").value(2))
						.andExpect(jsonPath("$.items[0].id").value(42))
						.andExpect(jsonPath("$.items[0].teamLead").value("Sana Roy"))
						.andExpect(jsonPath("$.items[0].manager").value("Aarohi Patel"))
						.andExpect(jsonPath("$.items[1].id").value(43));

				// Legacy chooser (no scope) also enforces project team boundary
				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("projectId", "84")
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.assignees.length()").value(2))
						.andExpect(jsonPath("$.assignees[0].id").value(42))
						.andExpect(jsonPath("$.assignees[1].id").value(43));

				// Wrong-team lead and regular employee are rejected
				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "project")
						.param("projectId", "84")
						.header("Authorization", salesLeadToken))
						.andExpect(status().isForbidden());

				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "project")
						.param("projectId", "84")
						.header("Authorization", devMktToken))
						.andExpect(status().isForbidden());
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});

		// Add >30 Marketing team members to verify opaque pagination (12-256 chars) & query/task binding
		for (int id = 200; id < 235; id++) {
			jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, DESIGNATION, DEPARTMENT, REPORTING_TO_MANAGER) "
					+ "VALUES (?, 'Alpha', ?, ?, 'true', 'Developer', 'Analyst', 'Marketing', '21')",
					id, "mkt_" + id, "Mkt Analyst " + id);
		}

		transactions.execute(status -> {
			try {
				String page1Body = mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "project")
						.param("projectId", "84")
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items.length()").value(30))
						.andReturn().getResponse().getContentAsString();
				Map<String, Object> page1 = objectMapper.readValue(page1Body, Map.class);
				String cursor = (String) page1.get("nextCursor");
				assertNotNull(cursor);
				assertTrue(cursor.length() >= 12 && cursor.length() <= 256);

				String page2Body = mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "project")
						.param("projectId", "84")
						.param("after", cursor)
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items.length()").value(7))
						.andReturn().getResponse().getContentAsString();
				Map<String, Object> page2 = objectMapper.readValue(page2Body, Map.class);
				assertNull(page2.get("nextCursor"));

				// Query mismatch rejects bound cursor
				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "project")
						.param("projectId", "84")
						.param("q", "Ravi")
						.param("after", cursor)
						.header("Authorization", leadMktToken))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_cursor"));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@Test
	@SuppressWarnings("unchecked")
	void createAndReassignEnforceEligibleTeamPreserveProjectMetadataAndEchoRevision() throws Exception {
		String leadMktToken = token("lead_mkt", "Sana Roy", "Team Lead", "Alpha", "Marketing");
		String dueAt = Instant.now().plus(3, ChronoUnit.DAYS).toString();

		transactions.execute(status -> {
			try {
				// Assigning Marketing project 84 task to Sales employee by ID or by name is forbidden (403)
				mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", leadMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectId\":84,\"assigneeId\":\"61\",\"dueAt\":\"" + dueAt + "\",\"module\":\"Cross team\"}"))
						.andExpect(status().isForbidden());

				mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", leadMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectId\":84,\"assignedTo\":\"Meera Sales\",\"dueAt\":\"" + dueAt + "\",\"module\":\"Cross team name\"}"))
						.andExpect(status().isForbidden());

				// Assigning standalone task outside authorized team is also forbidden (403)
				mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", leadMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"customer\":\"Acme\",\"productSuit\":\"Suite\",\"productTool\":\"Tool\",\"assigneeId\":\"61\",\"module\":\"Standalone wrong team\"}"))
						.andExpect(status().isForbidden());

				// Creating Marketing project task for Ravi (42) preserves project functionName & responsibility
				String createdBody = mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", leadMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectId\":84,\"assigneeId\":\"42\",\"dueAt\":\"" + dueAt + "\",\"module\":\"Launch assets\"}"))
						.andExpect(status().isCreated())
						.andExpect(jsonPath("$.projectId").value(84))
						.andExpect(jsonPath("$.assigneeId").value(42))
						.andExpect(jsonPath("$.functionName").value("Marketing"))
						.andExpect(jsonPath("$.responsibility").value("Campaign Owner"))
						.andExpect(jsonPath("$.reassignable").value(true))
						.andReturn().getResponse().getContentAsString();
				Map<String, Object> created = objectMapper.readValue(createdBody, Map.class);
				int taskId = ((Number) created.get("id")).intValue();

				// Reassignment assign-options with taskId echoes taskId and decimal string revision
				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "project")
						.param("projectId", "84")
						.param("taskId", String.valueOf(taskId))
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.projectId").value(84))
						.andExpect(jsonPath("$.taskId").value(taskId))
						.andExpect(jsonPath("$.revision").value("1"));

				// Mismatched projectId vs taskId is rejected
				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "project")
						.param("projectId", "85")
						.param("taskId", String.valueOf(taskId))
						.header("Authorization", token("lead_sales", "Karan Sales", "Team Lead", "Alpha", "Sales")))
						.andExpect(status().isForbidden());

				// Reassigning to Sales employee is rejected (403)
				mockMvc.perform(post("/api/mobile/tasks/" + taskId + "/reassign")
						.header("Authorization", leadMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"assigneeId\":\"61\",\"revision\":1}"))
						.andExpect(status().isForbidden());

				// Reassigning to in-team teammate Neha (43) with revision=1 succeeds
				mockMvc.perform(post("/api/mobile/tasks/" + taskId + "/reassign")
						.header("Authorization", leadMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"assigneeId\":\"43\",\"revision\":1}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.projectId").value(84))
						.andExpect(jsonPath("$.assigneeId").value(43))
						.andExpect(jsonPath("$.revision").value(2))
						.andExpect(jsonPath("$.reassignable").value(true));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@Test
	@SuppressWarnings("unchecked")
	void standaloneAssignOptionsEnforceScopePaginationReassignmentAndMdOnlyCompanyAccess() throws Exception {
		// Add an Admin in Alpha (not MD) and a second employee with duplicate display name in Sales
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, DESIGNATION, DEPARTMENT, REPORTING_TO_MANAGER) VALUES"
				+ " (5,'Alpha','admin_alpha','Alpha Admin','true','Admin','Admin','IT',NULL),"
				+ " (62,'Alpha','dev_sales_dup','Ravi Shah','true','User','Sales Rep','Sales','60')");

		String mdToken = token("md1", "Aarav MD", "MD", "Alpha", "Executive");
		String adminToken = token("admin_alpha", "Alpha Admin", "Admin", "Alpha", "IT");
		String pmMktToken = token("pm_mkt", "Aarohi Patel", "Project Manager", "Alpha", "Marketing");
		String leadMktToken = token("lead_mkt", "Sana Roy", "Team Lead", "Alpha", "Marketing");

		transactions.execute(status -> {
			try {
				// Unsupported scope is rejected (400)
				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "company")
						.header("Authorization", mdToken))
						.andExpect(status().isBadRequest());

				// Combining scope=team with projectId is rejected (400)
				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "team")
						.param("projectId", "84")
						.header("Authorization", mdToken))
						.andExpect(status().isBadRequest());

				// MD receives scope=company and can see Sales & Marketing employees
				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "team")
						.param("q", "Ravi")
						.header("Authorization", mdToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("company"))
						.andExpect(jsonPath("$.items.length()").value(2))
						.andExpect(jsonPath("$.items[0].id").value(42))
						.andExpect(jsonPath("$.items[0].department").value("Marketing"))
						.andExpect(jsonPath("$.items[1].id").value(62))
						.andExpect(jsonPath("$.items[1].department").value("Sales"));

				// Admin does NOT receive company-wide scope on standalone assign-options or standalone createTask
				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "team")
						.param("q", "Meera")
						.header("Authorization", adminToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("team"))
						.andExpect(jsonPath("$.items.length()").value(0));

				mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"customer\":\"Acme\",\"productSuit\":\"Suite\",\"productTool\":\"Tool\",\"assigneeId\":\"61\",\"module\":\"Admin cross-team\"}"))
						.andExpect(status().isForbidden());

				// PM receives managed scope; Team Lead receives team scope (excludes Sales)
				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "team")
						.param("q", "Meera")
						.header("Authorization", pmMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("managed"))
						.andExpect(jsonPath("$.items.length()").value(0));

				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "team")
						.param("q", "Ravi")
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("team"))
						.andExpect(jsonPath("$.items.length()").value(1))
						.andExpect(jsonPath("$.items[0].id").value(42));

				// Create standalone task as leadMkt and verify scope=team reassignment echoes taskId + revision
				String standaloneBody = mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", leadMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"customer\":\"Acme\",\"productSuit\":\"Suite\",\"productTool\":\"Tool\",\"assigneeId\":\"42\",\"module\":\"Standalone item\"}"))
						.andExpect(status().isCreated())
						.andExpect(jsonPath("$.assigneeId").value(42))
						.andReturn().getResponse().getContentAsString();
				int standaloneTaskId = ((Number) objectMapper.readValue(standaloneBody, Map.class).get("id")).intValue();

				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "team")
						.param("taskId", String.valueOf(standaloneTaskId))
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("team"))
						.andExpect(jsonPath("$.taskId").value(standaloneTaskId))
						.andExpect(jsonPath("$.revision").value("1"));

				// Reject standalone task with ambiguous display name instead of assigneeId
				mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", mdToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"customer\":\"Acme\",\"productSuit\":\"Suite\",\"productTool\":\"Tool\",\"assignedTo\":\"Ravi Shah\",\"module\":\"Ambiguous name\"}"))
						.andExpect(status().isBadRequest());
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});

		// Verify cursor pagination & query binding on scope=team
		for (int id = 200; id < 235; id++) {
			jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, DESIGNATION, DEPARTMENT, REPORTING_TO_MANAGER) "
					+ "VALUES (?, 'Alpha', ?, ?, 'true', 'Developer', 'Analyst', 'Marketing', '21')",
					id, "mkt_" + id, "Mkt Analyst " + id);
		}
		transactions.execute(status -> {
			try {
				String page1Body = mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "team")
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items.length()").value(30))
						.andReturn().getResponse().getContentAsString();
				String cursor = (String) objectMapper.readValue(page1Body, Map.class).get("nextCursor");
				assertNotNull(cursor);

				String page2Body = mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "team")
						.param("after", cursor)
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items.length()").value(8))
						.andReturn().getResponse().getContentAsString();
				assertNull(objectMapper.readValue(page2Body, Map.class).get("nextCursor"));

				mockMvc.perform(get("/api/mobile/tasks/assign-options")
						.param("scope", "team")
						.param("q", "Ravi")
						.param("after", cursor)
						.header("Authorization", leadMktToken))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_cursor"));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@Test
	void mdCanCreateTaskWithOnlyMandatoryFieldsAndOptionalFieldsEmptyOrNull() {
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, DESIGNATION, DEPARTMENT) "
				+ "VALUES (300, 'Alpha', 'md_user', 'Maya MD', 'true', 'MD', 'Managing Director', 'Executive')");
		String mdToken = token("md_user", "Maya MD", "MD", "Alpha", "Executive");
		String leadMktToken = token("lead_mkt", "Sana Roy", "Team Lead", "Alpha", "Marketing");

		transactions.execute(status -> {
			try {
				// MD can omit/null customer, productSuit, productTool, weightage, functionName, responsibility
				mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", mdToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"module\":\"MD Minimal Task\",\"assigneeId\":\"42\",\"dueAt\":\"2027-01-10T12:00:00Z\","
								+ "\"customer\":\"\",\"productSuit\":null,\"productTool\":\"\","
								+ "\"functionName\":\"\",\"responsibility\":\"\",\"weightage\":\"\"}"))
						.andExpect(status().isCreated())
						.andExpect(jsonPath("$.taskId").value(org.hamcrest.Matchers.startsWith("TASK-")))
						.andExpect(jsonPath("$.module").value("MD Minimal Task"))
						.andExpect(jsonPath("$.weightage").value("0"));

				// Invalid weightage (>100) rejected for MD
				mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", mdToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"module\":\"Bad Weight\",\"assigneeId\":\"42\",\"weightage\":\"150\"}"))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_weightage"));

				// Non-MD still requires customer, productSuit, productTool
				mockMvc.perform(post("/api/mobile/tasks")
						.header("Authorization", leadMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"module\":\"Lead Minimal\",\"assigneeId\":\"42\",\"customer\":\"\",\"productSuit\":\"\",\"productTool\":\"\"}"))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_request"));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	private String token(String username, String fullname, String role, String company, String dept) {
		return "Bearer " + jwtService.generateToken(new MobileUserClaims(
				username, fullname, role, company, "alpha", role, "HQ", dept, dept,
				Arrays.asList("Home", "PMS")));
	}
}
