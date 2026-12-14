package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.persistence.PersistenceException;
import javax.sql.DataSource;

import org.h2.jdbcx.JdbcDataSource;
import org.hibernate.Session;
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

import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.MobileProjectStaffingEvent;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.Update_Todays_Progress;
import com.velox.itsm.model.loginmaster;

class MobileProjectStaffingMigrationTest {

	private static final String TEST_SECRET = "ZVXmpqcVL998EIBFXxGYtkpSJDFGFFjco12zP3/JotU=";

	private SessionFactory sessions;
	private TransactionTemplate transactions;
	private DataSource dataSource;
	private JdbcTemplate jdbc;
	private MobilePmsService pms;
	private MobileLegacyStateReconciliationService legacyReconciliation;
	private JwtService jwtService;
	private MockMvc mockMvc;

	@BeforeEach
	void setup() throws Exception {
		JdbcDataSource h2 = new JdbcDataSource();
		h2.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
		dataSource = h2;

		try (Connection connection = dataSource.getConnection()) {
			ScriptUtils.executeSqlScript(connection,
					new FileSystemResource("docs/migrations/20261210_add_mobile_project_api_state.sql"));
			ScriptUtils.executeSqlScript(connection,
					new FileSystemResource("docs/migrations/20261210_add_mobile_task_api_state.sql"));
			ScriptUtils.executeSqlScript(connection,
					new FileSystemResource("ops/mysql/003-mobile-project-staffing-and-hierarchy.sql"));
		}

		LocalSessionFactoryBuilder builder = new LocalSessionFactoryBuilder(dataSource);
		builder.setProperty("hibernate.dialect", "org.hibernate.dialect.H2Dialect");
		builder.setProperty("hibernate.hbm2ddl.auto", "update");
		builder.addAnnotatedClasses(ProjectData.class, DaywiseTask.class, Update_Todays_Progress.class,
				MobileProjectApiState.class, MobileProjectStaffingEvent.class, MobileTaskApiState.class,
				loginmaster.class);
		sessions = builder.buildSessionFactory();
		HibernateTransactionManager txManager = new HibernateTransactionManager(sessions);
		txManager.afterPropertiesSet();
		transactions = new TransactionTemplate(txManager);
		jdbc = new JdbcTemplate(dataSource);

		MobileTaskCompletionService completions = new MobileTaskCompletionService(dataSource, false);
		pms = new MobilePmsService(sessions, completions);
		legacyReconciliation = new MobileLegacyStateReconciliationService(sessions, txManager);
		jwtService = new JwtService(TEST_SECRET, 60_000L);

		mockMvc = MockMvcBuilders.standaloneSetup(new MobileProjectController(pms, legacyReconciliation))
				.setControllerAdvice(new MobileApiExceptionHandler())
				.addInterceptors(new JwtAuthInterceptor(jwtService))
				.build();

		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE) VALUES"
				+ " (1,'Alpha','md_alpha','Aarav MD','true','MD'),"
				+ " (2,'Alpha','pm_alpha','Aarohi PM','true','Project Manager'),"
				+ " (3,'Alpha','dev_alpha','Ravi Dev','true','Developer'),"
				+ " (4,'Alpha','shared_1','Sam Shared','true','Developer'),"
				+ " (5,'Beta','shared_2','Sam Shared','true','Developer'),"
				+ " (6,'Beta','pm_beta','Beta PM','true','Project Manager')");
	}

	@AfterEach
	void tearDown() {
		if (sessions != null) {
			sessions.close();
		}
	}

	@Test
	void createProjectInitializesRevisionAndPersistsStaffingEventsIdempotently() {
		MobileUserClaims md = claims("md_alpha", "Aarav MD", "MD", "Alpha");
		MobileCreateProjectRequest req = new MobileCreateProjectRequest();
		req.setProjectName("Hierarchy Rollout");
		req.setCustomerName("Acme");
		req.setFunctionName("Engineering");
		req.setProductSuit("Suite");
		req.setProductTool("Tool");
		req.setProjectManagerId("2");

		Map<String, Object> created = transactions.execute(status -> pms.createProject(req, md));
		int projectId = ((Number) created.get("id")).intValue();

		MobileProjectApiState state = transactions.execute(status ->
				sessions.getCurrentSession().get(MobileProjectApiState.class, projectId));
		assertNotNull(state);
		assertEquals(1L, state.getRevision());
		assertEquals(Integer.valueOf(1), state.getActorLoginId());
		assertEquals(2, state.getProjectManagerLoginId());

		transactions.execute(status -> {
			Session session = sessions.getCurrentSession();
			MobileProjectStaffingEvent event = new MobileProjectStaffingEvent();
			event.setProjectSrNo(projectId);
			event.setRevision(2L);
			event.setCompany("Alpha");
			event.setActorLoginId(2);
			event.setProjectManagerLoginId(2);
			event.setPreviousTeamLeadLoginId(null);
			event.setTeamLeadLoginId(3);
			event.setIdempotencyKey("staffing-key-1");
			event.setPayloadHash("abc123");
			event.setCreatedAt(LocalDateTime.now());
			session.save(event);
			session.flush();
			return null;
		});

		assertThrows(PersistenceException.class, () -> transactions.execute(status -> {
			Session session = sessions.getCurrentSession();
			MobileProjectStaffingEvent dup = new MobileProjectStaffingEvent();
			dup.setProjectSrNo(projectId);
			dup.setRevision(3L);
			dup.setCompany("Alpha");
			dup.setActorLoginId(2);
			dup.setProjectManagerLoginId(2);
			dup.setTeamLeadLoginId(3);
			dup.setIdempotencyKey("staffing-key-1");
			dup.setPayloadHash("abc123");
			dup.setCreatedAt(LocalDateTime.now());
			session.save(dup);
			session.flush();
			return null;
		}));
	}

	@Test
	void legacyReconciliationInventoriesDryRunAndSafelyBackfillsUnambiguousAlphaRows() throws Exception {
		transactions.execute(status -> {
			Session s = sessions.getCurrentSession();
			// Alpha project 100: unambiguous SUBMITTEDBY
			ProjectData pAlpha = new ProjectData();
			pAlpha.setSR_NO(100);
			pAlpha.setPROJECTNAME("Alpha Legacy");
			pAlpha.setCUSTOMERNAME("Acme");
			pAlpha.setSUBMITTEDBY("Aarohi PM");
			s.save(pAlpha);

			// Cross-company duplicate name project 101: ambiguous SUBMITTEDBY
			ProjectData pAmbiguous = new ProjectData();
			pAmbiguous.setSR_NO(101);
			pAmbiguous.setPROJECTNAME("Shared Legacy");
			pAmbiguous.setCUSTOMERNAME("Acme");
			pAmbiguous.setSUBMITTEDBY("Sam Shared");
			s.save(pAmbiguous);

			// Beta project 102: belongs to Beta, must be ignored when reconciling Alpha
			ProjectData pBeta = new ProjectData();
			pBeta.setSR_NO(102);
			pBeta.setPROJECTNAME("Beta Legacy");
			pBeta.setCUSTOMERNAME("BetaCorp");
			pBeta.setSUBMITTEDBY("Beta PM");
			s.save(pBeta);

			// Open Alpha task 200: unambiguous assignee, valid ISO offset deadline
			DaywiseTask tValid = new DaywiseTask();
			tValid.setSR_NO(200);
			tValid.setTask_ID("Acme-200");
			tValid.setPROJECT_ID(100);
			tValid.setDEVELOPER_NAME("Ravi Dev");
			tValid.setASSIGNBY("Aarohi PM");
			tValid.setEND_DATE("2026-12-20T18:00:00+05:30");
			tValid.setSTATUS("Pending");
			s.save(tValid);

			// Open Alpha task 201: unambiguous assignee, legacy non-ISO deadline
			DaywiseTask tBadDate = new DaywiseTask();
			tBadDate.setSR_NO(201);
			tBadDate.setTask_ID("Acme-201");
			tBadDate.setPROJECT_ID(100);
			tBadDate.setDEVELOPER_NAME("Ravi Dev");
			tBadDate.setASSIGNBY("Aarohi PM");
			tBadDate.setEND_DATE("20-12-2026");
			tBadDate.setSTATUS("In Progress");
			s.save(tBadDate);

			// Open task 202: missing assignee in Alpha
			DaywiseTask tUnknown = new DaywiseTask();
			tUnknown.setSR_NO(202);
			tUnknown.setTask_ID("Acme-202");
			tUnknown.setPROJECT_ID(100);
			tUnknown.setDEVELOPER_NAME("Ghost User");
			tUnknown.setASSIGNBY("Aarohi PM");
			tUnknown.setEND_DATE("");
			tUnknown.setSTATUS("Pending");
			s.save(tUnknown);
			return null;
		});

		String adminToken = "Bearer " + jwtService.generateToken(claims("admin_alpha", "Alpha Admin", "Admin", "Alpha"));
		String mdToken = "Bearer " + jwtService.generateToken(claims("md_alpha", "Aarav MD", "MD", "Alpha"));

		mockMvc.perform(post("/api/mobile/projects/reconcile-legacy")
				.header("Authorization", mdToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"dryRun\":true}"))
				.andExpect(status().isForbidden());

		mockMvc.perform(post("/api/mobile/projects/reconcile-legacy")
				.header("Authorization", adminToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"dryRun\":true}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.dryRun").value(true))
				.andExpect(jsonPath("$.wouldBackfillProjectCount").value(1))
				.andExpect(jsonPath("$.wouldBackfillProjectIds[0]").value(100))
				.andExpect(jsonPath("$.unresolvedProjectCount").value(1))
				.andExpect(jsonPath("$.ineligibleDeadlineCount").value(2));

		Map<String, Object> applied = legacyReconciliation.reconcileLegacyState("Alpha", false);
		assertEquals(List.of(100), applied.get("backfilledProjectIds"));
		assertEquals(List.of(200, 201), applied.get("backfilledTaskIds"));
		assertEquals(1, ((Number) applied.get("unresolvedProjectCount")).intValue());
		assertEquals(1, ((Number) applied.get("unresolvedTaskCount")).intValue());
		assertEquals(2, ((Number) applied.get("ineligibleDeadlineCount")).intValue());

		MobileProjectApiState backfilledProject = transactions.execute(status ->
				sessions.getCurrentSession().get(MobileProjectApiState.class, 100));
		assertNotNull(backfilledProject);
		assertEquals("Alpha", backfilledProject.getCompany());
		assertEquals(2, backfilledProject.getProjectManagerLoginId());
		assertEquals(1L, backfilledProject.getRevision());

		MobileTaskApiState backfilledTask = transactions.execute(status ->
				sessions.getCurrentSession().get(MobileTaskApiState.class, 200));
		assertNotNull(backfilledTask);
		assertEquals(Integer.valueOf(3), backfilledTask.getAssigneeLoginId());
		assertEquals(1L, backfilledTask.getRevision());

		// Beta project 102 must remain untouched
		MobileProjectApiState betaState = transactions.execute(status ->
				sessions.getCurrentSession().get(MobileProjectApiState.class, 102));
		assertTrue(betaState == null);
	}

	private static MobileUserClaims claims(String username, String fullname, String role, String company) {
		return new MobileUserClaims(username, fullname, role, company, "co", role, "HQ", "Eng", "Eng",
				Arrays.asList("Home", "PMS"));
	}
}
