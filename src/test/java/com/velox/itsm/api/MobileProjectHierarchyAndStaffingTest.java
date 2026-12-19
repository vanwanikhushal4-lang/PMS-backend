package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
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
import com.velox.itsm.model.MobileProjectStaffingEvent;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.Update_Todays_Progress;
import com.velox.itsm.model.loginmaster;

class MobileProjectHierarchyAndStaffingTest {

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
				MobileProjectApiState.class, MobileProjectStaffingEvent.class, MobileTaskApiState.class,
				loginmaster.class);
		sessions = builder.buildSessionFactory();
		HibernateTransactionManager txManager = new HibernateTransactionManager(sessions);
		txManager.afterPropertiesSet();
		transactions = new TransactionTemplate(txManager);
		jdbc = new JdbcTemplate(dataSource);

		MobileTaskCompletionService completions = new MobileTaskCompletionService(dataSource, false);
		MobileHierarchyResolver hierarchyResolver = new MobileHierarchyResolver();
		MobileOpaqueCursor opaqueCursor = new MobileOpaqueCursor(TEST_SECRET);
		pms = new MobilePmsService(sessions, completions, hierarchyResolver, opaqueCursor);
		jwtService = new JwtService(TEST_SECRET, 60_000L);

		mockMvc = MockMvcBuilders.standaloneSetup(new MobileProjectController(pms))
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
	}

	@AfterEach
	void tearDown() {
		if (sessions != null) {
			sessions.close();
		}
	}

	@Test
	@SuppressWarnings("unchecked")
	void mdCreatesProjectPmSetsLeadAndStaffingOptionsAndRevisionsEnforceScope() throws Exception {
		String mdToken = token("md1", "Aarav MD", "MD", "Alpha");
		String pmMktToken = token("pm_mkt", "Aarohi Patel", "Project Manager", "Alpha");
		String pmSalesToken = token("pm_sales", "Vikram Sales", "Project Manager", "Alpha");
		String leadMktToken = token("lead_mkt", "Sana Roy", "Team Lead", "Alpha");
		String devMktToken = token("dev_mkt1", "Ravi Shah", "Developer", "Alpha");

		transactions.execute(status -> {
			try {
				// Only MD/Admin can request role=manager staffing options
				mockMvc.perform(get("/api/mobile/projects/staffing-options")
						.param("role", "manager")
						.header("Authorization", pmMktToken))
						.andExpect(status().isForbidden());

				mockMvc.perform(get("/api/mobile/projects/staffing-options")
						.param("role", "manager")
						.param("q", "Aarohi")
						.header("Authorization", mdToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.role").value("manager"))
						.andExpect(jsonPath("$.items.length()").value(1))
						.andExpect(jsonPath("$.items[0].id").value(17));

				// MD creates project 1 with PM=17 and no Team Lead yet (idempotent)
				String createPayload = "{\"projectName\":\"Q1 Launch\",\"customerName\":\"Acme\","
						+ "\"functionName\":\"Marketing\",\"productSuit\":\"Suite\",\"productTool\":\"Campaign\","
						+ "\"projectManagerId\":\"17\"}";
				String createdBody = mockMvc.perform(post("/api/mobile/projects")
						.header("Authorization", mdToken)
						.header("Idempotency-Key", "proj-create-1")
						.contentType(MediaType.APPLICATION_JSON)
						.content(createPayload))
						.andExpect(status().isCreated())
						.andExpect(jsonPath("$.projectManagerId").value(17))
						.andExpect(jsonPath("$.teamLeadId").doesNotExist())
						.andReturn().getResponse().getContentAsString();
				Map<String, Object> created = objectMapper.readValue(createdBody, Map.class);
				int projectId = ((Number) created.get("id")).intValue();

				// Same Idempotency-Key + same payload returns same project
				mockMvc.perform(post("/api/mobile/projects")
						.header("Authorization", mdToken)
						.header("Idempotency-Key", "proj-create-1")
						.contentType(MediaType.APPLICATION_JSON)
						.content(createPayload))
						.andExpect(status().isCreated())
						.andExpect(jsonPath("$.id").value(projectId));

				// Same Idempotency-Key + different payload returns 409 Conflict
				mockMvc.perform(post("/api/mobile/projects")
						.header("Authorization", mdToken)
						.header("Idempotency-Key", "proj-create-1")
						.contentType(MediaType.APPLICATION_JSON)
						.content(createPayload.replace("Q1 Launch", "Other Launch")))
						.andExpect(status().isConflict());

				// PM (17) gets staffing options for projectId: includes Marketing lead (21), excludes Sales lead (60)
				mockMvc.perform(get("/api/mobile/projects/staffing-options")
						.param("role", "lead")
						.param("projectId", String.valueOf(projectId))
						.param("q", "Sales")
						.header("Authorization", pmMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items.length()").value(0));

				mockMvc.perform(get("/api/mobile/projects/staffing-options")
						.param("role", "lead")
						.param("projectId", String.valueOf(projectId))
						.param("q", "Sana")
						.header("Authorization", pmMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items[0].id").value(21));

				// Spoofed projectManagerId cannot bypass authority for Sales PM
				mockMvc.perform(get("/api/mobile/projects/staffing-options")
						.param("role", "lead")
						.param("projectId", String.valueOf(projectId))
						.param("projectManagerId", "17")
						.header("Authorization", pmSalesToken))
						.andExpect(status().isForbidden());

				// GET /projects/{id} returns staffing block with per-viewer flags
				mockMvc.perform(get("/api/mobile/projects/" + projectId)
						.header("Authorization", pmMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data.staffing.projectManager.id").value(17))
						.andExpect(jsonPath("$.data.staffing.teamLead").doesNotExist())
						.andExpect(jsonPath("$.data.staffing.revision").value(1))
						.andExpect(jsonPath("$.data.staffing.canSetTeamLead").value(true))
						.andExpect(jsonPath("$.data.staffing.canAssignTasks").value(true));

				// PM sets Team Lead=21 via PATCH /projects/{id}/staffing
				mockMvc.perform(patch("/api/mobile/projects/" + projectId + "/staffing")
						.header("Authorization", pmMktToken)
						.header("Idempotency-Key", "staff-set-1")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"teamLeadId\":\"21\",\"revision\":1}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.id").value(projectId))
						.andExpect(jsonPath("$.staffing.teamLead.id").value(21))
						.andExpect(jsonPath("$.staffing.revision").value(2));

				// Idempotent retry returns same staffing receipt
				mockMvc.perform(patch("/api/mobile/projects/" + projectId + "/staffing")
						.header("Authorization", pmMktToken)
						.header("Idempotency-Key", "staff-set-1")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"teamLeadId\":\"21\",\"revision\":1}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.staffing.revision").value(2));

				// Stale revision with new key returns 409 Conflict
				mockMvc.perform(patch("/api/mobile/projects/" + projectId + "/staffing")
						.header("Authorization", pmMktToken)
						.header("Idempotency-Key", "staff-set-2")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"teamLeadId\":\"42\",\"revision\":1}"))
						.andExpect(status().isConflict());

				// Setting cross-team Sales lead returns 403 Forbidden
				mockMvc.perform(patch("/api/mobile/projects/" + projectId + "/staffing")
						.header("Authorization", pmMktToken)
						.header("Idempotency-Key", "staff-set-wrong")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"teamLeadId\":\"60\",\"revision\":2}"))
						.andExpect(status().isForbidden());

				// Team Lead sees canSetTeamLead=false, canAssignTasks=true on GET /projects/{id}
				mockMvc.perform(get("/api/mobile/projects/" + projectId)
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data.staffing.projectManager.id").value(17))
						.andExpect(jsonPath("$.data.staffing.projectManager.name").value("Aarohi Patel"))
						.andExpect(jsonPath("$.data.staffing.projectManager.department").value("Marketing"))
						.andExpect(jsonPath("$.data.staffing.teamLead.id").value(21))
						.andExpect(jsonPath("$.data.staffing.teamLead.name").value("Sana Roy"))
						.andExpect(jsonPath("$.data.staffing.teamLead.department").value("Marketing"))
						.andExpect(jsonPath("$.data.staffing.canSetTeamLead").value(false))
						.andExpect(jsonPath("$.data.staffing.canAssignTasks").value(true));

				// Developer in team cannot call PATCH /staffing (403)
				mockMvc.perform(patch("/api/mobile/projects/" + projectId + "/staffing")
						.header("Authorization", devMktToken)
						.header("Idempotency-Key", "staff-dev-try")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"teamLeadId\":\"42\",\"revision\":2}"))
						.andExpect(status().isForbidden());

				// Two distinct writes against revision 2: first succeeds (2 -> 3), second against revision 2 fails (409)
				mockMvc.perform(patch("/api/mobile/projects/" + projectId + "/staffing")
						.header("Authorization", mdToken)
						.header("Idempotency-Key", "staff-concurrent-a")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"teamLeadId\":\"42\",\"revision\":2}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.staffing.revision").value(3));

				mockMvc.perform(patch("/api/mobile/projects/" + projectId + "/staffing")
						.header("Authorization", pmMktToken)
						.header("Idempotency-Key", "staff-concurrent-b")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"teamLeadId\":\"21\",\"revision\":2}"))
						.andExpect(status().isConflict());
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@Test
	void projectDetailHandlesNullableProjectManagerAndRosterSearchFiltersAcrossPages() throws Exception {
		String mdToken = token("md1", "Aarav MD", "MD", "Alpha");
		// Inactive PM (999) results in projectManager: null on GET /projects/{id}
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, DESIGNATION, DEPARTMENT, REPORTING_TO_MANAGER) "
				+ "VALUES (999,'Alpha','pm_inactive','Inactive PM','false','Project Manager','PM','Marketing','1')");

		transactions.execute(status -> {
			Session s = sessions.getCurrentSession();
			ProjectData pd = new ProjectData();
			pd.setSR_NO(88);
			pd.setTask_ID("Acme-88");
			pd.setPROJECTNAME("Unassigned PM Project");
			pd.setCUSTOMERNAME("Acme");
			pd.setFUNCTION_NAME("Marketing");
			pd.setPRODUCTSUIT("Suite");
			pd.setPRODUCTTOOL("Campaign");
			pd.setSUBMITTEDBY("Aarav MD");
			s.save(pd);

			MobileProjectApiState ps = new MobileProjectApiState();
			ps.setProjectSrNo(88);
			ps.setCompany("Alpha");
			ps.setActorLoginId(1);
			ps.setProjectManagerLoginId(999);
			ps.setTeamLeadLoginId(21);
			ps.setRevision(4L);
			ps.setCreatedAt(LocalDateTime.now());
			ps.setUpdatedAt(LocalDateTime.now());
			s.save(ps);
			return null;
		});

		transactions.execute(status -> {
			try {
				mockMvc.perform(get("/api/mobile/projects/88")
						.header("Authorization", mdToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data.staffing.projectManager").value((Object) null))
						.andExpect(jsonPath("$.data.staffing.teamLead.id").value(21))
						.andExpect(jsonPath("$.data.staffing.revision").value(4));

				mockMvc.perform(get("/api/mobile/projects/88/team")
						.param("q", "Ravi")
						.header("Authorization", mdToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.total").value(1))
						.andExpect(jsonPath("$.items[0].id").value(42));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@Test
	@SuppressWarnings("unchecked")
	void projectTeamPreviewsCountsAndFilteredTasksEnforceBranchScopeAndCursorBinding() throws Exception {
		String pmMktToken = token("pm_mkt", "Aarohi Patel", "Project Manager", "Alpha");
		String leadMktToken = token("lead_mkt", "Sana Roy", "Team Lead", "Alpha");
		String devMktToken = token("dev_mkt1", "Ravi Shah", "Developer", "Alpha");
		String salesLeadToken = token("lead_sales", "Karan Sales", "Team Lead", "Alpha");

		transactions.execute(status -> {
			Session s = sessions.getCurrentSession();
			ProjectData pd = new ProjectData();
			pd.setSR_NO(84);
			pd.setTask_ID("Acme-84");
			pd.setPROJECTNAME("Campaign 84");
			pd.setCUSTOMERNAME("Acme");
			pd.setFUNCTION_NAME("Marketing");
			pd.setPRODUCTSUIT("Suite");
			pd.setPRODUCTTOOL("Campaign");
			pd.setSUBMITTEDBY("Aarohi Patel");
			s.save(pd);

			MobileProjectApiState ps = new MobileProjectApiState();
			ps.setProjectSrNo(84);
			ps.setCompany("Alpha");
			ps.setActorLoginId(1);
			ps.setProjectManagerLoginId(17);
			ps.setTeamLeadLoginId(21);
			ps.setRevision(1L);
			ps.setCreatedAt(LocalDateTime.now());
			ps.setUpdatedAt(LocalDateTime.now());
			s.save(ps);

			String futureDue = Instant.now().plus(2, ChronoUnit.DAYS).toString();
			String pastDue = Instant.now().minus(2, ChronoUnit.DAYS).toString();

			// Completed task 70 for Ravi (42)
			saveTask(s, 70, 84, 21, 42, "Ravi Shah", "Confirm campaign dates", "Completed",
					futureDue, LocalDateTime.now().minusHours(5));
			// Open + overdue task 71 for Ravi (42)
			saveTask(s, 71, 84, 21, 42, "Ravi Shah", "Review launch plan", "In progress",
					pastDue, LocalDateTime.now().minusHours(2));
			// Open task 72 for Ravi (42) - most recent open
			saveTask(s, 72, 84, 21, 42, "Ravi Shah", "Approve creative assets", "Pending",
					futureDue, LocalDateTime.now().minusHours(1));
			// Peer task 73 for Neha (43) - must stay hidden from Ravi (42)
			saveTask(s, 73, 84, 21, 43, "Neha Verma", "Budget review", "Pending",
					futureDue, LocalDateTime.now().minusMinutes(30));
			return null;
		});

		transactions.execute(status -> {
			try {
				// PM / Lead sees ancestors=[17], items=[21 (0 tasks), 42 (2 open, 1 completed, 1 overdue, previews=[72, 71]), 43 (1 open)]
				String leadTeamBody = mockMvc.perform(get("/api/mobile/projects/84/team")
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("project"))
						.andExpect(jsonPath("$.projectId").value(84))
						.andExpect(jsonPath("$.total").value(3))
						.andExpect(jsonPath("$.ancestors[0].id").value(17))
						.andExpect(jsonPath("$.ancestors[0].tasks").doesNotExist())
						.andExpect(jsonPath("$.items[0].id").value(21))
						.andExpect(jsonPath("$.items[0].tasks.open").value(0))
						.andExpect(jsonPath("$.items[0].tasks.previews.length()").value(0))
						.andExpect(jsonPath("$.items[1].id").value(42))
						.andExpect(jsonPath("$.items[1].tasks.open").value(2))
						.andExpect(jsonPath("$.items[1].tasks.completed").value(1))
						.andExpect(jsonPath("$.items[1].tasks.overdue").value(1))
						.andExpect(jsonPath("$.items[1].tasks.previews.length()").value(2))
						.andExpect(jsonPath("$.items[1].tasks.previews[0].id").value(72))
						.andExpect(jsonPath("$.items[1].tasks.previews[0].projectId").value(84))
						.andExpect(jsonPath("$.items[1].tasks.previews[0].assigneeId").value(42))
						.andExpect(jsonPath("$.items[1].tasks.previews[1].id").value(71))
						.andReturn().getResponse().getContentAsString();
				assertFalse(leadTeamBody.isEmpty());

				// Regular employee (42) sees own team roster (42, 43) with 42's tasks visible and peer 43's tasks hidden (0)
				mockMvc.perform(get("/api/mobile/projects/84/team")
						.header("Authorization", devMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items[0].id").value(42))
						.andExpect(jsonPath("$.items[0].tasks.open").value(2))
						.andExpect(jsonPath("$.items[1].id").value(43))
						.andExpect(jsonPath("$.items[1].tasks.open").value(0))
						.andExpect(jsonPath("$.items[1].tasks.previews.length()").value(0));

				// Outsider (Sales Lead 60) gets 403 on project 84 team and tasks
				mockMvc.perform(get("/api/mobile/projects/84/team")
						.header("Authorization", salesLeadToken))
						.andExpect(status().isForbidden());
				mockMvc.perform(get("/api/mobile/projects/84/tasks")
						.header("Authorization", salesLeadToken))
						.andExpect(status().isForbidden());

				// GET /projects/84/tasks with assigneeId=42 and q="launch" + bound cursor paging
				String tasksPage1Body = mockMvc.perform(get("/api/mobile/projects/84/tasks")
						.param("assigneeId", "42")
						.param("limit", "2")
						.header("Authorization", pmMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.assigneeId").value(42))
						.andExpect(jsonPath("$.items.length()").value(2))
						.andExpect(jsonPath("$.items[0].projectId").value(84))
						.andExpect(jsonPath("$.items[0].assigneeId").value(42))
						.andExpect(jsonPath("$.items[0].reassignable").value(true))
						.andReturn().getResponse().getContentAsString();
				Map<String, Object> tasksPage1 = objectMapper.readValue(tasksPage1Body, Map.class);
				String cursor = (String) tasksPage1.get("nextCursor");
				assertNotNull(cursor);

				// Page 2 with same assigneeId returns remaining task 70
				mockMvc.perform(get("/api/mobile/projects/84/tasks")
						.param("assigneeId", "42")
						.param("cursor", cursor)
						.param("limit", "2")
						.header("Authorization", pmMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.assigneeId").value(42))
						.andExpect(jsonPath("$.items.length()").value(1))
						.andExpect(jsonPath("$.items[0].id").value(70))
						.andExpect(jsonPath("$.nextCursor").doesNotExist());

				// Empty page still echoes assigneeId in envelope
				mockMvc.perform(get("/api/mobile/projects/84/tasks")
						.param("assigneeId", "21")
						.header("Authorization", pmMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.assigneeId").value(21))
						.andExpect(jsonPath("$.items.length()").value(0));

				// Reusing cursor without matching assigneeId fails with 400 invalid_cursor
				mockMvc.perform(get("/api/mobile/projects/84/tasks")
						.param("assigneeId", "43")
						.param("cursor", cursor)
						.header("Authorization", pmMktToken))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_cursor"));

				// Regular employee (42) gets reassignable=false and cannot see peer task 73 even if filtering by assigneeId=43
				mockMvc.perform(get("/api/mobile/projects/84/tasks")
						.param("assigneeId", "43")
						.header("Authorization", devMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.assigneeId").value(43))
						.andExpect(jsonPath("$.items.length()").value(0));

				mockMvc.perform(get("/api/mobile/projects/84/tasks")
						.param("q", "launch")
						.header("Authorization", devMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items.length()").value(1))
						.andExpect(jsonPath("$.items[0].id").value(71))
						.andExpect(jsonPath("$.items[0].reassignable").value(false));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	private static void saveTask(Session s, int id, int projectId, int actorId, int assigneeId,
			String devName, String module, String status, String dueAt, LocalDateTime createdAt) {
		DaywiseTask task = new DaywiseTask();
		task.setSR_NO(id);
		task.setTask_ID("Acme-" + id);
		task.setPROJECT_ID(projectId);
		task.setCUSTOMERNAME("Acme");
		task.setPRODUCTSUIT("Suite");
		task.setPRODUCTTOOL("Campaign");
		task.setMODULE_NAME(module);
		task.setDEVELOPER_NAME(devName);
		task.setASSIGNBY("Sana Roy");
		task.setTEAM_LEADER("Sana Roy");
		task.setEND_DATE(dueAt);
		task.setSTATUS(status);
		s.save(task);

		MobileTaskApiState state = new MobileTaskApiState();
		state.setTaskSrNo(id);
		state.setCompany("Alpha");
		state.setActorLoginId(actorId);
		state.setAssigneeLoginId(assigneeId);
		state.setRevision(1L);
		state.setCreatedAt(createdAt);
		state.setUpdatedAt(createdAt);
		s.save(state);
	}

	private String token(String username, String fullname, String role, String company) {
		return "Bearer " + jwtService.generateToken(new MobileUserClaims(
				username, fullname, role, company, "alpha", role, "HQ", "Marketing", "Marketing",
				Arrays.asList("Home", "PMS")));
	}
}
