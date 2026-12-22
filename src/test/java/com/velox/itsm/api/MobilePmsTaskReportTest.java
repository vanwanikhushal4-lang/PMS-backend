package com.velox.itsm.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import org.h2.jdbcx.JdbcDataSource;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.hibernate5.HibernateTransactionManager;
import org.springframework.orm.hibernate5.LocalSessionFactoryBuilder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;

import com.velox.itsm.model.AssignTaskDetails;
import com.velox.itsm.model.ClientFeedback;
import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.TeamFeedback;
import com.velox.itsm.model.TlMaster;
import com.velox.itsm.model.loginmaster;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies today and date-range DaywiseTask report endpoints for Admin, MD, Project Manager, and Team Lead
 * end-to-end against Hibernate/H2.
 */
class MobilePmsTaskReportTest {

	private static final String TEST_SECRET = "ZVXmpqcVL998EIBFXxGYtkpSJDFGFFjco12zP3/JotU=";
	private static final DateTimeFormatter DOT_FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy");
	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

	private SessionFactory sessions;
	private TransactionTemplate transactions;
	private JdbcTemplate jdbc;
	private JwtService jwtService;
	private MockMvc mockMvc;
	private LocalDate today;

	@BeforeEach
	void setup() {
		JdbcDataSource h2 = new JdbcDataSource();
		h2.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
		DataSource dataSource = h2;

		LocalSessionFactoryBuilder builder = new LocalSessionFactoryBuilder(dataSource);
		builder.setProperty("hibernate.dialect", "org.hibernate.dialect.H2Dialect");
		builder.setProperty("hibernate.hbm2ddl.auto", "create-drop");
		builder.addAnnotatedClasses(loginmaster.class, DaywiseTask.class, MobileTaskApiState.class,
				MobileProjectApiState.class, ProjectData.class, AssignTaskDetails.class,
				TeamFeedback.class, ClientFeedback.class, TlMaster.class);
		sessions = builder.buildSessionFactory();
		HibernateTransactionManager txManager = new HibernateTransactionManager(sessions);
		txManager.afterPropertiesSet();
		transactions = new TransactionTemplate(txManager);
		jdbc = new JdbcTemplate(dataSource);

		jwtService = new JwtService(TEST_SECRET, 60_000L);
		MobilePmsDashboardService service = new MobilePmsDashboardService(sessions);
		mockMvc = MockMvcBuilders.standaloneSetup(new MobilePmsDashboardController(service))
				.setControllerAdvice(new MobileApiExceptionHandler())
				.addInterceptors(new JwtAuthInterceptor(jwtService))
				.build();

		today = LocalDate.now(IST);
		String todayDot = today.format(DOT_FMT);
		String threeDaysAgoDot = today.minusDays(3).format(DOT_FMT);
		String tenDaysAgoDot = today.minusDays(10).format(DOT_FMT);
		// 20:00Z on day-2 is 01:30+05:30 on day-1 in Asia/Kolkata.
		String utcCrossingToYesterdayIst = today.minusDays(2) + "T20:00:00Z";

		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE) VALUES"
				+ " (1,'Alpha','admin1','Nina Admin','True','Admin'),"
				+ " (2,'Alpha','pm1','Aarohi PM','True','Project Manager'),"
				+ " (3,'Alpha','admin_off','Old Admin','False','Admin'),"
				+ " (4,'Alpha','dev1','Ravi Dev','True','Developer'),"
				+ " (5,'Beta','beta_admin','Beta Admin','True','Admin'),"
				+ " (6,'Beta','beta_dev','Beta Dev','True','Developer'),"
				+ " (7,'Alpha','md1','Aarav MD','True','MD'),"
				+ " (8,'Alpha','lead1','Sana Lead','True','Team Lead'),"
				+ " (9,'Alpha','lead_off','Old Lead','False','Team Lead')");

		transactions.execute(status -> {
			Session s = sessions.getCurrentSession();
			saveProject(s, 10, "Alpha", 2);
			saveProject(s, 20, "Beta", 5);

			// 101: Alpha task assigned today, pending and not overdue
			saveTask(s, 101, 10, "Alpha", 4, "Ravi Dev", "Pending", todayDot,
					today.plusDays(2).format(DOT_FMT), "Acme", "Module A");
			// 102: Alpha task assigned today, completed
			saveTask(s, 102, 10, "Alpha", 4, "Ravi Dev", "Completed", todayDot,
					today.format(DOT_FMT), "Acme", "Module B");
			// 103: Alpha task assigned 3 days ago, overdue, due UTC crossing to yesterday IST
			saveTask(s, 103, 10, "Alpha", 4, "Ravi Dev", "Pending", threeDaysAgoDot,
					utcCrossingToYesterdayIst, "Globex", "Module C");
			// 104: Alpha task assigned 10 days ago, On Hold
			saveTask(s, 104, 10, "Alpha", 4, "Ravi Dev", "On Hold", tenDaysAgoDot,
					today.plusDays(5).format(DOT_FMT), "Globex", "Module D");
			// 201: Beta task assigned today (must be isolated from Alpha admin)
			saveTask(s, 201, 20, "Beta", 6, "Beta Dev", "Pending", todayDot,
					today.plusDays(1).format(DOT_FMT), "BetaCorp", "Beta Module");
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
	void taskChartUsesCurrentAdminScopeAndIncludesPeopleWithoutTasks() {
		jdbc.update("DELETE FROM LOGINMASTER WHERE LOGINID IN (7, 8, 9)");
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, DESIGNATION, REPORTING_TO_MANAGER) VALUES"
				+ " (7,'Alpha','lead1','Legacy Lead','True','Developer','Jr. Team Leader','pm1'),"
				+ " (8,'Alpha','new_hire','Ravi Dev','True','Developer',NULL,'7')");
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = '7' WHERE LOGINID = 4");
		jdbc.update("UPDATE DAYWISETASK SET STATUS = 'In Progress' WHERE SR_NO = 101");

		transactions.execute(status -> {
			try {
				String path = "/api/mobile/pms/reports/task-chart";
				mockMvc.perform(get(path).header("Authorization", tokenFor("admin1", "Admin", "Alpha")))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data.scope.kind").value("company"))
						.andExpect(jsonPath("$.data.scope.viewerUsername").value("admin1"))
						.andExpect(jsonPath("$.data.people.length()").value(4))
						.andExpect(jsonPath("$.data.people[0].kind").value("manager"))
						.andExpect(jsonPath("$.data.people[1].id").value(4))
						.andExpect(jsonPath("$.data.people[1].parentId").value(7))
						.andExpect(jsonPath("$.data.people[1].counts.completed").value(1))
						.andExpect(jsonPath("$.data.people[1].counts.inProgress").value(1))
						.andExpect(jsonPath("$.data.people[1].counts.delayed").value(1))
						.andExpect(jsonPath("$.data.people[1].counts.other").value(1))
						.andExpect(jsonPath("$.data.people[2].kind").value("lead"))
						.andExpect(jsonPath("$.data.people[2].parentId").value(2))
						.andExpect(jsonPath("$.data.people[3].id").value(8))
						.andExpect(jsonPath("$.data.people[3].counts.completed").value(0))
						.andExpect(jsonPath("$.data.unassigned.delayed").value(0));
				mockMvc.perform(get(path).header("Authorization", tokenFor("pm1", "Project Manager", "Alpha")))
						.andExpect(status().isForbidden());
				mockMvc.perform(get(path).header("Authorization", tokenFor("dev1", "Admin", "Alpha")))
						.andExpect(status().isForbidden());
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@Test
	void taskChartUsesLegacyTeamMasterWhenReportingLinesAreMissing() {
		jdbc.update("DELETE FROM LOGINMASTER WHERE LOGINID IN (7, 8, 9)");
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE) VALUES"
				+ " (7,'Alpha','legacy_pm','Legacy Implementer','True','Implementor'),"
				+ " (8,'Alpha','legacy_lead','Legacy Lead','True','Developer'),"
				+ " (9,'Alpha','legacy_dev','New Employee','True','Developer'),"
				+ " (10,'Beta','dup','New Employee','True','Developer'),"
				+ " (11,'Alpha','unique_dev','Other Employee','True','Developer')");
		transactions.execute(status -> {
			Session s = sessions.getCurrentSession();
			TlMaster team = new TlMaster();
			team.setSR_NO(1);
			team.setImplementerName("Legacy Implementer");
			team.setTeam_Leader("Legacy Lead");
			team.setDeveloper("Other Employee");
			s.save(team);
			TlMaster ambiguous = new TlMaster();
			ambiguous.setSR_NO(2);
			ambiguous.setImplementerName("Legacy Implementer");
			ambiguous.setTeam_Leader("Legacy Lead");
			ambiguous.setDeveloper("New Employee");
			s.save(ambiguous);
			try {
				mockMvc.perform(get("/api/mobile/pms/reports/task-chart")
						.header("Authorization", tokenFor("admin1", "Admin", "Alpha")))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data.people.length()").value(5))
						.andExpect(jsonPath("$.data.people[2].id").value(7))
						.andExpect(jsonPath("$.data.people[2].kind").value("manager"))
						.andExpect(jsonPath("$.data.people[3].id").value(8))
						.andExpect(jsonPath("$.data.people[3].parentId").value(7))
						.andExpect(jsonPath("$.data.people[4].id").value(11))
						.andExpect(jsonPath("$.data.people[4].parentId").value(8))
						.andExpect(jsonPath("$.data.people[4].counts.completed").value(0));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@Test
	void chartColorsFollowPmsStatusAndTimeOfDeadline() {
		Instant now = Instant.parse("2026-12-21T09:00:00Z");
		assertEquals("completed", MobilePmsDashboardService.chartStatus("Completed", "20.12.2026", now));
		assertEquals("delayed", MobilePmsDashboardService.chartStatus("Pending", "2026-12-21T13:00:00+05:30", now));
		assertEquals("delayed", MobilePmsDashboardService.chartStatus("In Progress", "21.12.2026 13:00", now));
		assertEquals("inProgress", MobilePmsDashboardService.chartStatus("In Progress", "2026-12-21T16:00:00+05:30", now));
		assertEquals("inProgress", MobilePmsDashboardService.chartStatus("Pending", "21.12.2026", now));
		assertEquals("other", MobilePmsDashboardService.chartStatus("On Hold", "20.12.2026", now));
	}

	@Test
	void todayReportReturnsCompanyScopedSummaryAndFilters() {
		setReportingChain();
		transactions.execute(status -> {
			try {
				mockMvc.perform(get("/api/mobile/pms/reports/today")
						.header("Authorization", tokenFor("admin1", "Admin", "Alpha")))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.status").value("success"))
						.andExpect(jsonPath("$.data.reportType").value("today"))
						.andExpect(jsonPath("$.data.scope.kind").value("company"))
						.andExpect(jsonPath("$.data.dateBy").value("assignDate"))
						.andExpect(jsonPath("$.data.from").value(today.toString()))
						.andExpect(jsonPath("$.data.to").value(today.toString()))
						.andExpect(jsonPath("$.data.total").value(2))
						.andExpect(jsonPath("$.data.summary.pending").value(1))
						.andExpect(jsonPath("$.data.summary.completed").value(1))
						.andExpect(jsonPath("$.data.items[0].id").value(102))
						.andExpect(jsonPath("$.data.items[1].id").value(101));

				mockMvc.perform(get("/api/mobile/pms/reports/today")
						.param("status", "Pending")
						.param("customer", "Acme")
						.header("Authorization", tokenFor("admin1", "Admin", "Alpha")))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data.total").value(1))
						.andExpect(jsonPath("$.data.items[0].id").value(101));

				mockMvc.perform(get("/api/mobile/pms/reports/today")
						.param("dateBy", "assignDate")
						.header("Authorization", tokenFor("md1", "MD", "Alpha")))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.status").value("success"))
						.andExpect(jsonPath("$.data.reportType").value("today"))
						.andExpect(jsonPath("$.data.scope.kind").value("company"))
						.andExpect(jsonPath("$.data.scope.viewerUsername").value("md1"))
						.andExpect(jsonPath("$.data.scope.companyCode").value("alpha"))
						.andExpect(jsonPath("$.data.total").value(2))
						.andExpect(jsonPath("$.data.items[0].id").value(102))
						.andExpect(jsonPath("$.data.items[1].id").value(101));

				for (String[] viewer : new String[][] {
						{ "pm1", "Project Manager" },
						{ "lead1", "Team Lead" }
				}) {
					mockMvc.perform(get("/api/mobile/pms/reports/today")
							.param("dateBy", "assignDate")
							.header("Authorization", tokenFor(viewer[0], viewer[1], "Alpha")))
							.andExpect(status().isOk())
							.andExpect(jsonPath("$.status").value("success"))
							.andExpect(jsonPath("$.data.reportType").value("today"))
							.andExpect(jsonPath("$.data.scope.kind").value("managed"))
							.andExpect(jsonPath("$.data.scope.viewerUsername").value(viewer[0]))
							.andExpect(jsonPath("$.data.scope.companyCode").value("alpha"))
							.andExpect(jsonPath("$.data.total").value(2))
							.andExpect(jsonPath("$.data.items[0].id").value(102))
							.andExpect(jsonPath("$.data.items[1].id").value(101));
				}
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@Test
	void dateRangeReportSupportsIsoUtcAndDmyAndValidatesBounds() {
		setReportingChain();
		transactions.execute(status -> {
			try {
				mockMvc.perform(get("/api/mobile/pms/reports/date-range")
						.param("from", today.minusDays(4).toString())
						.param("to", today.toString())
						.header("Authorization", tokenFor("admin1", "Admin", "Alpha")))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data.reportType").value("date-range"))
						.andExpect(jsonPath("$.data.total").value(3))
						.andExpect(jsonPath("$.data.summary.overdue").value(1))
						.andExpect(jsonPath("$.data.items[0].id").value(103))
						.andExpect(jsonPath("$.data.items[1].id").value(102))
						.andExpect(jsonPath("$.data.items[2].id").value(101));

				mockMvc.perform(get("/api/mobile/pms/reports/date-range")
						.param("from", today.minusDays(4).toString())
						.param("to", today.toString())
						.param("dateBy", "assignDate")
						.header("Authorization", tokenFor("md1", "MD", "Alpha")))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data.reportType").value("date-range"))
						.andExpect(jsonPath("$.data.scope.kind").value("company"))
						.andExpect(jsonPath("$.data.total").value(3))
						.andExpect(jsonPath("$.data.items[0].id").value(103));

				for (String[] viewer : new String[][] {
						{ "pm1", "Project Manager" },
						{ "lead1", "Team Lead" }
				}) {
					mockMvc.perform(get("/api/mobile/pms/reports/date-range")
							.param("from", today.minusDays(4).toString())
							.param("to", today.toString())
							.param("dateBy", "assignDate")
							.header("Authorization", tokenFor(viewer[0], viewer[1], "Alpha")))
							.andExpect(status().isOk())
							.andExpect(jsonPath("$.data.reportType").value("date-range"))
							.andExpect(jsonPath("$.data.scope.kind").value("managed"))
							.andExpect(jsonPath("$.data.total").value(3))
							.andExpect(jsonPath("$.data.items[0].id").value(103));
				}

				// dueDate converts 20:00Z on (today-2) to (today-1) in Asia/Kolkata
				mockMvc.perform(get("/api/mobile/pms/reports/date-range")
						.param("from", today.minusDays(1).format(DOT_FMT))
						.param("to", today.minusDays(1).format(DOT_FMT))
						.param("dateBy", "dueDate")
						.header("Authorization", tokenFor("admin1", "Admin", "Alpha")))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data.total").value(1))
						.andExpect(jsonPath("$.data.items[0].id").value(103))
						.andExpect(jsonPath("$.data.items[0].overdue").value(true));

				mockMvc.perform(get("/api/mobile/pms/reports/date-range")
						.param("from", today.toString())
						.param("to", today.minusDays(1).toString())
						.header("Authorization", tokenFor("admin1", "Admin", "Alpha")))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_date_range"));

				mockMvc.perform(get("/api/mobile/pms/reports/date-range")
						.param("from", today.toString())
						.header("Authorization", tokenFor("admin1", "Admin", "Alpha")))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_date_range"));

				mockMvc.perform(get("/api/mobile/pms/reports/today")
						.param("dateBy", "unknownField")
						.header("Authorization", tokenFor("admin1", "Admin", "Alpha")))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_date_field"));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@Test
	void managedReportsExcludeSelfAndUnrelatedTasksAndFollowCurrentReportingRelationships() throws Exception {
		setReportingChain();
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE)"
				+ " VALUES (11,'Alpha','other_dev','Other Dev','True','Developer')");
		transactions.executeWithoutResult(status -> {
			Session s = sessions.getCurrentSession();
			String date = today.format(DOT_FMT);
			saveTask(s, 105, 10, "Alpha", 2, "Aarohi PM", "Pending", date, date, "Acme", "PM task");
			saveTask(s, 106, 10, "Alpha", 8, "Sana Lead", "Pending", date, date, "Acme", "Lead task");
			saveTask(s, 107, 10, "Alpha", 11, "Other Dev", "Completed", date, date, "Acme", "Unrelated task");
			saveTask(s, 108, 10, "Alpha", 4, "Ravi Dev", "Pending", date, date, "Acme", "Legacy task");
			s.delete(s.get(MobileTaskApiState.class, 108));
			saveTask(s, 109, 10, "Alpha", 11, "Ravi Dev", "Pending", date, date, "Acme", "Conflicting name");
			saveTask(s, 110, 10, "Alpha", 4, "Ravi Dev", "Pending", date, date, "Acme", "Unassigned task");
			s.get(MobileTaskApiState.class, 110).setAssigneeLoginId(null);
		});
		jdbc.update("UPDATE LOGINMASTER SET ROLE_TYPE = 'Developer', DESIGNATION = 'Jr. Team Leader' WHERE LOGINID = 8");
		assertTodayScope("md1", "MD", "company", 110, 109, 108, 107, 106, 105, 102, 101);
		assertManagedToday("pm1", "Project Manager", 108, 106, 102, 101);
		assertManagedToday("lead1", "Developer", 108, 102, 101);

		// A transfer takes effect even when the viewer continues to use the same token role.
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = NULL WHERE LOGINID = 4");
		assertManagedToday("lead1", "Developer");
		assertManagedToday("pm1", "Project Manager", 106);
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = '8' WHERE LOGINID = 7");
		assertTodayScope("md1", "MD", "company", 110, 109, 108, 107, 106, 105, 102, 101);
		assertManagedToday("pm1", "Project Manager");
		jdbc.update("UPDATE LOGINMASTER SET DESIGNATION = NULL WHERE LOGINID = 8");
		transactions.executeWithoutResult(status -> {
			try {
				mockMvc.perform(get("/api/mobile/pms/reports/today")
						.header("Authorization", tokenFor("lead1", "Team Lead", "Alpha")))
						.andExpect(status().isForbidden());
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
		});
	}

	private void assertManagedToday(String username, String role, Integer... expectedIds) {
		assertTodayScope(username, role, "managed", expectedIds);
	}

	private void assertTodayScope(String username, String role, String scopeKind, Integer... expectedIds) {
		transactions.executeWithoutResult(status -> {
			try {
				ResultActions response = mockMvc.perform(get("/api/mobile/pms/reports/today")
						.header("Authorization", tokenFor(username, role, "Alpha")))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data.scope.kind").value(scopeKind))
						.andExpect(jsonPath("$.data.scope.viewerUsername").value(username))
						.andExpect(jsonPath("$.data.scope.companyCode").value("alpha"))
						.andExpect(jsonPath("$.data.total").value(expectedIds.length))
						.andExpect(jsonPath("$.data.summary.total").value(expectedIds.length))
						.andExpect(jsonPath("$.data.items.length()").value(expectedIds.length));
				for (int index = 0; index < expectedIds.length; index++) {
					response.andExpect(jsonPath("$.data.items[" + index + "].id").value(expectedIds[index]));
				}
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
		});
	}

	private void setReportingChain() {
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = '7' WHERE LOGINID = 2");
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = 'pm1' WHERE LOGINID = 8");
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = '8' WHERE LOGINID = 4");
	}

	@Test
	void blocksUnauthorizedRolesInactiveAndDemotedAccountsWith403() {
		transactions.execute(status -> {
			try {
				mockMvc.perform(get("/api/mobile/pms/reports/today")
						.header("Authorization", tokenFor("dev1", "Developer", "Alpha")))
						.andExpect(status().isForbidden());

				mockMvc.perform(get("/api/mobile/pms/reports/date-range")
						.param("from", today.toString())
						.param("to", today.toString())
						.header("Authorization", tokenFor("admin_off", "Admin", "Alpha")))
						.andExpect(status().isForbidden());

				mockMvc.perform(get("/api/mobile/pms/reports/today")
						.header("Authorization", tokenFor("lead_off", "Team Lead", "Alpha")))
						.andExpect(status().isForbidden());

				// Even if an older token claims Admin or MD, demoting ROLE_TYPE in LOGINMASTER blocks access immediately
				mockMvc.perform(get("/api/mobile/pms/reports/today")
						.header("Authorization", tokenFor("dev1", "Admin", "Alpha")))
						.andExpect(status().isForbidden());
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	private String tokenFor(String username, String role, String company) {
		MobileUserClaims claims = new MobileUserClaims(
				username, username, role, company, company.toLowerCase(), role, "HQ", "Eng", "Eng", List.of("Home", "PMS"));
		return "Bearer " + jwtService.generateToken(claims);
	}

	private static void saveProject(Session s, int id, String company, int pmId) {
		ProjectData project = new ProjectData();
		project.setSR_NO(id);
		project.setPROJECTNAME("Project " + id);
		project.setSUBMITTEDBY(pmId == 2 ? "Aarohi PM" : "Beta Admin");
		s.save(project);

		MobileProjectApiState state = new MobileProjectApiState();
		state.setProjectSrNo(id);
		state.setCompany(company);
		state.setProjectManagerLoginId(pmId);
		state.setRevision(1L);
		state.setCreatedAt(LocalDateTime.now());
		state.setUpdatedAt(LocalDateTime.now());
		s.save(state);
	}

	private static void saveTask(Session s, int id, int projectId, String company, int assigneeId,
			String devName, String status, String assignDate, String endDate, String customer, String module) {
		DaywiseTask task = new DaywiseTask();
		task.setSR_NO(id);
		task.setTask_ID("TSK-" + id);
		task.setPROJECT_ID(projectId);
		task.setDEVELOPER_NAME(devName);
		task.setASSIGNBY("Aarohi PM");
		task.setSTATUS(status);
		task.setAssign_date(assignDate);
		task.setSTART_DATE(assignDate);
		task.setEND_DATE(endDate);
		task.setCUSTOMERNAME(customer);
		task.setMODULE_NAME(module);
		s.save(task);

		MobileTaskApiState state = new MobileTaskApiState();
		state.setTaskSrNo(id);
		state.setCompany(company);
		state.setActorLoginId(assigneeId);
		state.setAssigneeLoginId(assigneeId);
		state.setRevision(1L);
		state.setCreatedAt(LocalDateTime.now());
		state.setUpdatedAt(LocalDateTime.now());
		s.save(state);
	}
}
