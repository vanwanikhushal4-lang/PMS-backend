package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.hibernate5.HibernateTransactionManager;
import org.springframework.orm.hibernate5.LocalSessionFactoryBuilder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.MobileDeviceToken;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.ReviseDateHistory;
import com.velox.itsm.model.TaskOverdueDelivery;
import com.velox.itsm.model.loginmaster;
import com.velox.itsm.model.mail_config;

class MobileOverdueEscalationTest {

	private SessionFactory sessions;
	private TransactionTemplate transactions;
	private HibernateTransactionManager txManager;
	private JdbcTemplate jdbc;
	private MobileOverdueNotificationService overdue;

	@BeforeEach
	void setup() {
		JdbcDataSource h2 = new JdbcDataSource();
		h2.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
		DataSource dataSource = h2;

		LocalSessionFactoryBuilder builder = new LocalSessionFactoryBuilder(dataSource);
		builder.setProperty("hibernate.dialect", "org.hibernate.dialect.H2Dialect");
		builder.setProperty("hibernate.hbm2ddl.auto", "create-drop");
		builder.addAnnotatedClasses(DaywiseTask.class, MobileTaskApiState.class, ProjectData.class,
				MobileProjectApiState.class, TaskOverdueDelivery.class, MobileDeviceToken.class,
				ReviseDateHistory.class, mail_config.class, loginmaster.class);
		sessions = builder.buildSessionFactory();
		txManager = new HibernateTransactionManager(sessions);
		txManager.afterPropertiesSet();
		transactions = new TransactionTemplate(txManager);
		jdbc = new JdbcTemplate(dataSource);

		MobileTaskCompletionService completions = new MobileTaskCompletionService(dataSource, false);
		overdue = new MobileOverdueNotificationService(sessions, true, completions);

		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, REPORTING_TO_MANAGER) VALUES"
				+ " (1,'Alpha','md_alpha','Aarav MD','true','MD',NULL),"
				+ " (5,'Alpha','admin_alpha','Alpha Admin','true','Admin',NULL),"
				+ " (17,'Alpha','pm_mkt','Aarohi Patel','true','Project Manager','1'),"
				+ " (18,'Alpha','rm_other','Other Reporting Mgr','true','Manager','1'),"
				+ " (21,'Alpha','lead_mkt','Sana Roy','true','Team Lead','17'),"
				+ " (42,'Alpha','dev_mkt1','Ravi Shah','true','Developer','18'),"
				+ " (99,'Beta','md_beta','Beta MD','true','MD',NULL)");

		transactions.execute(status -> {
			Session s = sessions.getCurrentSession();
			ProjectData pd = new ProjectData();
			pd.setSR_NO(84);
			pd.setTask_ID("Acme-84");
			pd.setPROJECTNAME("Campaign 84");
			s.save(pd);

			MobileProjectApiState ps = new MobileProjectApiState();
			ps.setProjectSrNo(84);
			ps.setCompany("Alpha");
			ps.setProjectManagerLoginId(17);
			ps.setTeamLeadLoginId(21);
			ps.setRevision(1L);
			ps.setCreatedAt(LocalDateTime.now());
			ps.setUpdatedAt(LocalDateTime.now());
			s.save(ps);
			return null;
		});
	}

	@Test
	void sendsIosAndAndroidAlertsOncePerStageAndChecksProviderReceipts() {
		ReflectionTestUtils.setField(overdue, "pushEnabled", true);
		LocalDateTime due = LocalDateTime.of(2026, 12, 10, 10, 0);
		MobileExpoPushClient expo = mock(MobileExpoPushClient.class);
		String leadIos = "ExpoPushToken[lead-ios]";
		String leadAndroid = "ExpoPushToken[lead-android]";
		String pmAndroid = "ExpoPushToken[pm-android]";
		String mdIos = "ExpoPushToken[md-ios]";
		String developerIos = "ExpoPushToken[developer-ios]";
		when(expo.send(anyString(), anyString())).thenAnswer(call ->
				new MobileExpoPushClient.Result(MobileExpoPushClient.Outcome.TICKETED, call.getArgument(1), null));
		when(expo.receipt(anyString())).thenReturn(MobileExpoPushClient.Result.retry("EXPO_RECEIPT_PENDING"),
				new MobileExpoPushClient.Result(MobileExpoPushClient.Outcome.ACCEPTED, null, null));
		MobileOverduePushWorker worker = new MobileOverduePushWorker(sessions, txManager, overdue, expo, true);
		transactions.executeWithoutResult(status -> {
			saveProjectTask(sessions.getCurrentSession(), 706, 84, 42, "Ravi Shah",
					due.atOffset(ZoneOffset.UTC).toString(), "Pending");
			register("dev_mkt1", "Developer", "Alpha", developerIos, "IOS");
			register("lead_mkt", "Team Lead", "Alpha", leadIos, "IOS");
			register("lead_mkt", "Team Lead", "Alpha", leadAndroid, "ANDROID");
			register("pm_mkt", "Project Manager", "Alpha", pmAndroid, "ANDROID");
			register("md_alpha", "MD", "Alpha", mdIos, "IOS");
			register("md_beta", "MD", "Beta", "ExpoPushToken[other-company]", "IOS");
		});
		for (int hour : new int[] {1, 24, 48, 72}) {
			LocalDateTime now = due.plusHours(hour);
			scanAt(now);
			worker.scanAt(now);
			scanAt(now.plusMinutes(15));
			worker.scanAt(now.plusMinutes(15));
			worker.scanAt(now.plusMinutes(30));
		}
		assertEquals(5, pushCount("ACCEPTED"));
		verify(expo, times(5)).send(anyString(), anyString());
		verify(expo).send(eq(developerIos), anyString());
		verify(expo).send(eq(leadIos), anyString());
		verify(expo).send(eq(leadAndroid), anyString());
		verify(expo).send(eq(pmAndroid), anyString());
		verify(expo).send(eq(mdIos), anyString());
		verify(expo, times(6)).receipt(anyString());

		transactions.executeWithoutResult(status -> saveProjectTask(sessions.getCurrentSession(), 707, 84, 42,
				"Ravi Shah", due.atOffset(ZoneOffset.UTC).toString(), "Pending"));
		scanAt(due.plusHours(73));
		transactions.executeWithoutResult(status -> {
			sessions.getCurrentSession().get(DaywiseTask.class, 707).setSTATUS("Completed");
		});
		worker.scanAt(due.plusHours(73));
		assertEquals(5, pushCount("CANCELLED"));
		verify(expo, times(5)).send(anyString(), anyString());
	}

	private int pushCount(String status) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM TASK_OVERDUE_DELIVERY WHERE CHANNEL = 'PUSH' "
				+ "AND DELIVERY_STATUS = ?", Integer.class, status);
	}

	private void register(String username, String role, String company, String token, String platform) {
		MobileUserClaims claims = new MobileUserClaims(username, username, role, company,
				"co", role, "HQ", "Marketing", "Marketing", Arrays.asList("PMS"));
		MobileDeviceTokenRequest request = new MobileDeviceTokenRequest();
		request.setToken(token);
		request.setPlatform(platform);
		overdue.registerDevice(claims, request);
	}

	@AfterEach
	void tearDown() {
		if (sessions != null) {
			sessions.close();
		}
	}

	@Test
	void advancesControlledClockAcrossThresholdsDeduplicatesAndTargetsPmAndMd() {
		LocalDateTime dueUtc = LocalDateTime.of(2026, 12, 10, 10, 0, 0);
		String dueIso = dueUtc.atOffset(ZoneOffset.UTC).toString();

		transactions.execute(status -> {
			Session s = sessions.getCurrentSession();
			saveProjectTask(s, 701, 84, 42, "Ravi Shah", dueIso, "Pending");
			return null;
		});

		// +1h: only ASSIGNEE (42)
		scanAt(dueUtc.plusHours(1));
		assertEquals(1, feedFor("dev_mkt1", "Ravi Shah", "Developer", "Alpha").size());
		assertEquals("TASK_OVERDUE", feedFor("dev_mkt1", "Ravi Shah", "Developer", "Alpha").get(0).get("type"));
		assertEquals("ASSIGNEE", feedFor("dev_mkt1", "Ravi Shah", "Developer", "Alpha").get(0).get("stage"));
		assertTrue(feedFor("lead_mkt", "Sana Roy", "Team Lead", "Alpha").isEmpty());

		// +24h: TEAM_LEAD (21) receives event
		scanAt(dueUtc.plusHours(24));
		List<Map<String, Object>> leadFeed = feedFor("lead_mkt", "Sana Roy", "Team Lead", "Alpha");
		assertEquals(1, leadFeed.size());
		assertEquals("TASK_OVERDUE_ESCALATION", leadFeed.get(0).get("type"));
		assertEquals("TEAM_LEAD", leadFeed.get(0).get("stage"));
		assertTrue(OffsetDateTime.parse((String) leadFeed.get(0).get("createdAt")) != null);

		// +48h: PROJECT_MANAGER (17) receives event, NOT Reporting Manager (18)
		scanAt(dueUtc.plusHours(48));
		List<Map<String, Object>> pmFeed = feedFor("pm_mkt", "Aarohi Patel", "Project Manager", "Alpha");
		assertEquals(1, pmFeed.size());
		assertEquals("TASK_OVERDUE_ESCALATION", pmFeed.get(0).get("type"));
		assertEquals("PROJECT_MANAGER", pmFeed.get(0).get("stage"));
		assertTrue(feedFor("rm_other", "Other Reporting Mgr", "Manager", "Alpha").isEmpty());

		// +72h: same-company MD (1) receives event, NOT Admin (5) and NOT Beta MD (99)
		scanAt(dueUtc.plusHours(72));
		List<Map<String, Object>> mdFeed = feedFor("md_alpha", "Aarav MD", "MD", "Alpha");
		assertEquals(1, mdFeed.size());
		assertEquals("TASK_OVERDUE_ESCALATION", mdFeed.get(0).get("type"));
		assertEquals("MD", mdFeed.get(0).get("stage"));
		assertTrue(feedFor("admin_alpha", "Alpha Admin", "Admin", "Alpha").isEmpty());
		assertTrue(feedFor("md_beta", "Beta MD", "MD", "Beta").isEmpty());

		// Replay scanner at +72h and +96h: zero duplicates
		scanAt(dueUtc.plusHours(72));
		scanAt(dueUtc.plusHours(96));
		assertEquals(1, feedFor("dev_mkt1", "Ravi Shah", "Developer", "Alpha").size());
		assertEquals(1, feedFor("lead_mkt", "Sana Roy", "Team Lead", "Alpha").size());
		assertEquals(1, feedFor("pm_mkt", "Aarohi Patel", "Project Manager", "Alpha").size());
		assertEquals(1, feedFor("md_alpha", "Aarav MD", "MD", "Alpha").size());
	}

	@Test
	void handlesCompletedCancelledRevisedDeadlinesUnstaffedAndHistoricalEvents() {
		LocalDateTime dueUtc = LocalDateTime.of(2026, 12, 10, 10, 0, 0);
		String dueIso = dueUtc.atOffset(ZoneOffset.UTC).toString();

		transactions.execute(status -> {
			Session s = sessions.getCurrentSession();
			// Unstaffed project 85 (no teamLeadLoginId)
			ProjectData pd85 = new ProjectData();
			pd85.setSR_NO(85);
			pd85.setTask_ID("Acme-85");
			pd85.setPROJECTNAME("Unstaffed");
			s.save(pd85);

			MobileProjectApiState ps85 = new MobileProjectApiState();
			ps85.setProjectSrNo(85);
			ps85.setCompany("Alpha");
			ps85.setProjectManagerLoginId(17);
			ps85.setTeamLeadLoginId(null);
			ps85.setRevision(1L);
			ps85.setCreatedAt(LocalDateTime.now());
			ps85.setUpdatedAt(LocalDateTime.now());
			s.save(ps85);

			saveProjectTask(s, 702, 84, 42, "Ravi Shah", dueIso, "Pending");
			saveProjectTask(s, 703, 84, 42, "Ravi Shah", dueIso, "Cancelled");
			saveProjectTask(s, 704, 85, 42, "Ravi Shah", dueIso, "Pending");

			// Preserve historical ADMIN event for admin_alpha
			TaskOverdueDelivery legacyAdmin = new TaskOverdueDelivery();
			legacyAdmin.setEventKey("legacy-admin-event-key");
			legacyAdmin.setCompany("Alpha");
			legacyAdmin.setTaskSrNo(702);
			legacyAdmin.setTaskKey("Acme-702");
			legacyAdmin.setDueAt(dueUtc);
			legacyAdmin.setDeadlineKey("legacy-key");
			legacyAdmin.setStage("ADMIN");
			legacyAdmin.setRecipientKey("5");
			legacyAdmin.setRecipientLoginId(5);
			legacyAdmin.setChannel("IN_APP");
			legacyAdmin.setDeliveryStatus("DELIVERED");
			legacyAdmin.setMessage("Historical admin delivery");
			legacyAdmin.setAttempts(0);
			legacyAdmin.setCreatedAt(dueUtc.plusDays(3));
			legacyAdmin.setUpdatedAt(dueUtc.plusDays(3));
			s.save(legacyAdmin);
			return null;
		});

		// Complete task 702 before 24h; cancelled 703 emits nothing; unstaffed 704 records UNRESOLVED for TEAM_LEAD
		scanAt(dueUtc.plusHours(1));
		transactions.execute(status -> {
			DaywiseTask t702 = sessions.getCurrentSession().get(DaywiseTask.class, 702);
			t702.setSTATUS("Completed");
			sessions.getCurrentSession().update(t702);
			return null;
		});
		scanAt(dueUtc.plusHours(25));
		// Team lead never gets 702 (completed), 703 (cancelled), or 704 (unstaffed)
		assertTrue(feedFor("lead_mkt", "Sana Roy", "Team Lead", "Alpha").isEmpty());
		assertEquals(Integer.valueOf(1), jdbc.queryForObject(
				"SELECT COUNT(*) FROM TASK_OVERDUE_DELIVERY WHERE TASK_SR_NO = 704 AND STAGE = 'TEAM_LEAD' AND DELIVERY_STATUS = 'UNRESOLVED'",
				Integer.class));

		// Historical ADMIN event stays visible in admin_alpha feed as TASK_OVERDUE_ESCALATION
		List<Map<String, Object>> adminFeed = feedFor("admin_alpha", "Alpha Admin", "Admin", "Alpha");
		assertEquals(1, adminFeed.size());
		assertEquals("ADMIN", adminFeed.get(0).get("stage"));
		assertEquals("TASK_OVERDUE_ESCALATION", adminFeed.get(0).get("type"));

		// Extended deadline on task 705 gets its own schedule
		transactions.execute(status -> {
			Session s = sessions.getCurrentSession();
			saveProjectTask(s, 705, 84, 42, "Ravi Shah", dueIso, "Pending");
			return null;
		});
		scanAt(dueUtc.plusHours(1));
		assertEquals(1, feedFor("dev_mkt1", "Ravi Shah", "Developer", "Alpha").stream()
				.filter(m -> Integer.valueOf(705).equals(m.get("taskId"))).count());

		LocalDateTime revisedDue = dueUtc.plusDays(5);
		String revisedIso = revisedDue.atOffset(ZoneOffset.UTC).toString();
		transactions.execute(status -> {
			Session s = sessions.getCurrentSession();
			DaywiseTask t705 = s.get(DaywiseTask.class, 705);
			t705.setEND_DATE(revisedIso);
			s.update(t705);

			ReviseDateHistory history = new ReviseDateHistory();
			history.setSR_NO(1);
			history.setTASK_ID("Acme-705");
			history.setEND_DATE(dueIso);
			history.setREVISE_END_DATE(revisedIso);
			s.save(history);
			return null;
		});

		// Before revised deadline: no new events
		scanAt(revisedDue.minusHours(1));
		assertEquals(1, feedFor("dev_mkt1", "Ravi Shah", "Developer", "Alpha").stream()
				.filter(m -> Integer.valueOf(705).equals(m.get("taskId"))).count());

		// After revised deadline: new ASSIGNEE event created for the new deadline revision
		scanAt(revisedDue.plusHours(1));
		assertEquals(2, feedFor("dev_mkt1", "Ravi Shah", "Developer", "Alpha").stream()
				.filter(m -> Integer.valueOf(705).equals(m.get("taskId"))).count());
	}

	private void scanAt(LocalDateTime nowUtc) {
		transactions.execute(status -> {
			overdue.scanOverdueTasks(nowUtc);
			return null;
		});
	}

	private List<Map<String, Object>> feedFor(String username, String fullname, String role, String company) {
		MobileUserClaims claims = new MobileUserClaims(
				username, fullname, role, company, "co", role, "HQ", "Marketing", "Marketing",
				Arrays.asList("Home", "PMS"));
		return transactions.execute(status -> overdue.listInAppEvents(claims, 50));
	}

	private static void saveProjectTask(Session s, int id, int projectId, int assigneeId,
			String devName, String dueIso, String status) {
		DaywiseTask task = new DaywiseTask();
		task.setSR_NO(id);
		task.setTask_ID("Acme-" + id);
		task.setPROJECT_ID(projectId);
		task.setDEVELOPER_NAME(devName);
		task.setEND_DATE(dueIso);
		task.setSTATUS(status);
		s.save(task);

		MobileTaskApiState state = new MobileTaskApiState();
		state.setTaskSrNo(id);
		state.setCompany("Alpha");
		state.setActorLoginId(21);
		state.setAssigneeLoginId(assigneeId);
		state.setRevision(1L);
		state.setCreatedAt(LocalDateTime.now());
		state.setUpdatedAt(LocalDateTime.now());
		s.save(state);
	}
}
