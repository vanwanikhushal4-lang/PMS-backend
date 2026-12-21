package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import org.h2.jdbcx.JdbcDataSource;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.json.JSONArray;
import org.json.JSONObject;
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

import com.velox.itsm.dao.LoginDao;
import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.loginmaster;
import com.velox.itsm.service.LoginService;

class MobileCapabilityServiceTest {

	private static final String TEST_SECRET = "ZVXmpqcVL998EIBFXxGYtkpSJDFGFFjco12zP3/JotU=";

	private SessionFactory sessions;
	private TransactionTemplate transactions;
	private DataSource dataSource;
	private JdbcTemplate jdbc;
	private MobileTaskCompletionService completions;

	@BeforeEach
	void setup() {
		JdbcDataSource h2 = new JdbcDataSource();
		h2.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
		dataSource = h2;

		LocalSessionFactoryBuilder builder = new LocalSessionFactoryBuilder(dataSource);
		builder.setProperty("hibernate.dialect", "org.hibernate.dialect.H2Dialect");
		builder.setProperty("hibernate.hbm2ddl.auto", "create-drop");
		builder.addAnnotatedClasses(loginmaster.class, MobileProjectApiState.class,
				MobileTaskApiState.class, DaywiseTask.class);
		sessions = builder.buildSessionFactory();
		HibernateTransactionManager txManager = new HibernateTransactionManager(sessions);
		txManager.afterPropertiesSet();
		transactions = new TransactionTemplate(txManager);
		jdbc = new JdbcTemplate(dataSource);
		completions = new MobileTaskCompletionService(dataSource, false);

		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE) VALUES"
				+ " (1,'Alpha','md1','Aarav MD','true','MD'),"
				+ " (2,'Alpha','pm1','Aarohi PM','true','Project Manager'),"
				+ " (3,'Alpha','lead1','Sana Lead','true','Team Lead'),"
				+ " (4,'Alpha','dev1','Ravi Dev','true','Developer'),"
				+ " (5,'Alpha','emp_plain','Plain Emp','true','User'),"
				+ " (6,'Alpha','inactive1','Old Emp','false','Developer'),"
				+ " (7,'Alpha','admin1','Nina Admin','true','Admin'),"
				+ " (8,'Alpha','admin_inactive','Old Admin','false','Admin')");

		transactions.execute(status -> {
			Session s = sessions.getCurrentSession();
			MobileProjectApiState project = new MobileProjectApiState();
			project.setProjectSrNo(84);
			project.setCompany("Alpha");
			project.setProjectManagerLoginId(2);
			project.setTeamLeadLoginId(3);
			project.setRevision(1L);
			project.setCreatedAt(LocalDateTime.now());
			project.setUpdatedAt(LocalDateTime.now());
			s.save(project);

			DaywiseTask task = new DaywiseTask();
			task.setSR_NO(71);
			task.setTask_ID("Acme-71");
			task.setPROJECT_ID(84);
			task.setSTATUS("Pending");
			s.save(task);

			MobileTaskApiState taskState = new MobileTaskApiState();
			taskState.setTaskSrNo(71);
			taskState.setCompany("Alpha");
			taskState.setActorLoginId(3);
			taskState.setAssigneeLoginId(4);
			taskState.setRevision(1L);
			taskState.setCreatedAt(LocalDateTime.now());
			taskState.setUpdatedAt(LocalDateTime.now());
			s.save(taskState);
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
	void doesNotAdvertiseUnreleasedHierarchyCapabilitiesWhenDisabled() {
		MobileCapabilityService service = new MobileCapabilityService(sessions, completions, false, false, false);
		MobileUserClaims pm = claims("pm1", "Aarohi PM", "Project Manager", "Alpha",
				Arrays.asList("Home", "PMS", "users.team.read", "projects.team.read", "projects.staffing.manage"));

		List<String> perms = transactions.execute(status -> service.resolvePermissions(pm));
		assertEquals(Arrays.asList("Home", "PMS", "tasks.assigned-to-me",
				MobileCapabilityService.CAP_PMS_REPORTS_READ), perms);

		MobileCapabilityService defaultService = new MobileCapabilityService(sessions, completions);
		List<String> defaultPerms = transactions.execute(status -> defaultService.resolvePermissions(pm));
		assertEquals(Arrays.asList("Home", "PMS", "tasks.assigned-to-me", "users.team.read",
				"projects.staffing.manage", "projects.team.read", MobileCapabilityService.CAP_PMS_REPORTS_READ),
				defaultPerms);
	}

	@Test
	void computesRoleAndProjectCapabilitiesWhenEnabled() {
		MobileCapabilityService service = new MobileCapabilityService(sessions, completions, true, true, true);

		List<String> mdPerms = transactions.execute(status -> service.resolvePermissions(
				claims("md1", "Aarav MD", "MD", "Alpha", List.of("Home", "PMS"))));
		assertTrue(mdPerms.contains("users.team.read"));
		assertTrue(mdPerms.contains("projects.team.read"));
		assertTrue(mdPerms.contains("projects.staffing.manage"));
		assertTrue(mdPerms.contains("tasks.assigned-to-me"));

		List<String> leadPerms = transactions.execute(status -> service.resolvePermissions(
				claims("lead1", "Sana Lead", "Team Lead", "Alpha", List.of("Home", "PMS"))));
		assertTrue(leadPerms.contains("users.team.read"));
		assertTrue(leadPerms.contains("projects.team.read"));
		assertTrue(leadPerms.contains("tasks.assigned-to-me"));
		assertFalse(leadPerms.contains("projects.staffing.manage"));

		// Dev without PMS permission, assigned to project 84 task, gets projects.team.read + users.team.read + tasks.assigned-to-me
		List<String> devPerms = transactions.execute(status -> service.resolvePermissions(
				claims("dev1", "Ravi Dev", "Developer", "Alpha", List.of("Home"))));
		assertTrue(devPerms.contains("users.team.read"));
		assertTrue(devPerms.contains("projects.team.read"));
		assertTrue(devPerms.contains("tasks.assigned-to-me"));
		assertFalse(devPerms.contains("projects.staffing.manage"));

		// Plain employee with no project tasks/PMS gets users.team.read + tasks.assigned-to-me only
		List<String> plainPerms = transactions.execute(status -> service.resolvePermissions(
				claims("emp_plain", "Plain Emp", "User", "Alpha", List.of("Home"))));
		assertTrue(plainPerms.contains("users.team.read"));
		assertTrue(plainPerms.contains("tasks.assigned-to-me"));
		assertFalse(plainPerms.contains("projects.team.read"));
		assertFalse(plainPerms.contains("projects.staffing.manage"));

		// Inactive user gets no dynamic capabilities
		List<String> inactivePerms = transactions.execute(status -> service.resolvePermissions(
				claims("inactive1", "Old Emp", "Developer", "Alpha", List.of("Home", "projects.staffing.manage"))));
		assertEquals(List.of("Home"), inactivePerms);
	}

	@Test
	void grantsReportCapabilityAndDashboardGuardToAuthorizedRoles() {
		MobileCapabilityService service = new MobileCapabilityService(sessions, completions, true, true, true);

		List<String> adminPerms = transactions.execute(status -> service.resolvePermissions(
				claims("admin1", "Nina Admin", "Admin", "Alpha", List.of("Home", "PMS"))));
		assertTrue(adminPerms.contains(MobileCapabilityService.CAP_PMS_REPORTS_READ));

		List<String> mdPerms = transactions.execute(status -> service.resolvePermissions(
				claims("md1", "Aarav MD", "MD", "Alpha", List.of("Home", "PMS"))));
		assertTrue(mdPerms.contains(MobileCapabilityService.CAP_PMS_REPORTS_READ));

		List<String> pmPerms = transactions.execute(status -> service.resolvePermissions(
				claims("pm1", "Aarohi PM", "Project Manager", "Alpha", List.of("Home", "PMS"))));
		assertTrue(pmPerms.contains(MobileCapabilityService.CAP_PMS_REPORTS_READ));

		List<String> leadPerms = transactions.execute(status -> service.resolvePermissions(
				claims("lead1", "Sana Lead", "Team Lead", "Alpha", List.of("Home", "PMS"))));
		assertTrue(leadPerms.contains(MobileCapabilityService.CAP_PMS_REPORTS_READ));

		// Forged capability claim must be stripped for non-authorized roles and inactive accounts
		List<String> devPerms = transactions.execute(status -> service.resolvePermissions(
				claims("dev1", "Ravi Dev", "Developer", "Alpha",
						List.of("Home", "PMS", MobileCapabilityService.CAP_PMS_REPORTS_READ))));
		assertFalse(devPerms.contains(MobileCapabilityService.CAP_PMS_REPORTS_READ));

		List<String> inactiveAdminPerms = transactions.execute(status -> service.resolvePermissions(
				claims("admin_inactive", "Old Admin", "Admin", "Alpha",
						List.of("Home", MobileCapabilityService.CAP_PMS_REPORTS_READ))));
		assertFalse(inactiveAdminPerms.contains(MobileCapabilityService.CAP_PMS_REPORTS_READ));

		MobilePmsDashboardService dashboardService = new MobilePmsDashboardService(sessions);
		transactions.execute(status -> {
			assertEquals(7, dashboardService.requireActiveReportViewer(
					claims("admin1", "Nina Admin", "Admin", "Alpha", List.of("Home"))).getLOGINID());
			assertEquals(1, dashboardService.requireActiveReportViewer(
					claims("md1", "Aarav MD", "MD", "Alpha", List.of("Home"))).getLOGINID());
			assertEquals(2, dashboardService.requireActiveReportViewer(
					claims("pm1", "Aarohi PM", "Project Manager", "Alpha", List.of("Home"))).getLOGINID());
			assertEquals(3, dashboardService.requireActiveReportViewer(
					claims("lead1", "Sana Lead", "Team Lead", "Alpha", List.of("Home"))).getLOGINID());

			MobileApiException devEx = org.junit.jupiter.api.Assertions.assertThrows(
					MobileApiException.class,
					() -> dashboardService.requireActiveReportViewer(
							claims("dev1", "Ravi Dev", "Developer", "Alpha", List.of("Home"))));
			assertEquals(403, devEx.getStatus().value());

			MobileApiException demotedEx = org.junit.jupiter.api.Assertions.assertThrows(
					MobileApiException.class,
					() -> dashboardService.requireActiveReportViewer(
							claims("dev1", "Ravi Dev", "MD", "Alpha", List.of("Home"))));
			assertEquals(403, demotedEx.getStatus().value());

			MobileApiException inactiveEx = org.junit.jupiter.api.Assertions.assertThrows(
					MobileApiException.class,
					() -> dashboardService.requireActiveReportViewer(
							claims("admin_inactive", "Old Admin", "Admin", "Alpha", List.of("Home"))));
			assertEquals(403, inactiveEx.getStatus().value());
			return null;
		});
	}

	@Test
	void authLoginAndMeReturnCapabilitiesAlongsideLegacyPermissions() throws Exception {
		LoginService loginService = mock(LoginService.class);
		LoginDao loginDao = mock(LoginDao.class);
		JwtService jwtService = new JwtService(TEST_SECRET, 60_000L);
		MobileAuthService authService = mock(MobileAuthService.class);
		MobileUserService userService = mock(MobileUserService.class);
		MobileCapabilityService capabilityService = new MobileCapabilityService(
				sessions, completions, true, true, true);

		JSONObject authRow = new JSONObject();
		authRow.put("STATUS", "Pass");
		authRow.put("USERNAME", "lead1");
		authRow.put("FULLNAME", "Sana Lead");
		authRow.put("ROLE", "Team Lead");
		authRow.put("companyname", "Alpha");
		authRow.put("DESIGNATION", "Team Lead");
		authRow.put("BRANCH", "HQ");
		authRow.put("DEPARTMENT", "Marketing");
		authRow.put("GROUP", "Marketing");
		authRow.put("SIDEBARSCOPE", "Home,PMS");
		when(loginService.getAuthentication("lead1", "secret", "alpha"))
				.thenReturn(new JSONArray().put(authRow));
		when(loginDao.checkMFAType("lead1", "Team Lead")).thenReturn(new JSONArray());

		MobileAuthController controller = new MobileAuthController(
				loginService, loginDao, jwtService, authService, userService, completions, capabilityService);
		MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
				.addMappedInterceptors(new String[] { "/api/mobile/auth/me", "/api/mobile/auth/logout" },
						new JwtAuthInterceptor(jwtService))
				.build();

		transactions.execute(status -> {
			try {
				mockMvc.perform(post("/api/mobile/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"companyCode\":\"alpha\",\"username\":\"lead1\",\"password\":\"secret\"}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.permissions[0]").value("Home"))
						.andExpect(jsonPath("$.permissions[1]").value("PMS"))
						.andExpect(jsonPath("$.permissions[2]").value("tasks.assigned-to-me"))
						.andExpect(jsonPath("$.permissions[3]").value("users.team.read"))
						.andExpect(jsonPath("$.permissions[4]").value("projects.team.read"))
						.andExpect(jsonPath("$.permissions[5]").value("pms.reports.read"));

				String token = jwtService.generateToken(claims(
						"lead1", "Sana Lead", "Team Lead", "Alpha", Arrays.asList("Home", "PMS")));
				mockMvc.perform(get("/api/mobile/auth/me")
						.header("Authorization", "Bearer " + token))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.permissions[0]").value("Home"))
						.andExpect(jsonPath("$.permissions[1]").value("PMS"))
						.andExpect(jsonPath("$.permissions[2]").value("tasks.assigned-to-me"))
						.andExpect(jsonPath("$.permissions[3]").value("users.team.read"))
						.andExpect(jsonPath("$.permissions[4]").value("projects.team.read"))
						.andExpect(jsonPath("$.permissions[5]").value("pms.reports.read"));

				mockMvc.perform(post("/api/mobile/auth/logout")
						.header("Authorization", "Bearer " + token))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.status").value("logged_out"));
				org.mockito.Mockito.verify(loginService, org.mockito.Mockito.never())
						.setactivestatus(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("Logout"));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	private static MobileUserClaims claims(String username, String fullname, String role,
			String company, List<String> perms) {
		return new MobileUserClaims(username, fullname, role, company, "alpha", role, "HQ", "Eng", "Eng", perms);
	}
}
