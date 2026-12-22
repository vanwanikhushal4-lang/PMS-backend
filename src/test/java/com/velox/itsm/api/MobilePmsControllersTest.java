package com.velox.itsm.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Verifies role guards, routing, and normalized JSON contracts for Phase 3 PMS mobile endpoints.
 */
class MobilePmsControllersTest {

	private static final String TEST_SECRET = "ZVXmpqcVL998EIBFXxGYtkpSJDFGFFjco12zP3/JotU=";

	private JwtService jwtService;
	private MobilePmsService pmsService;
	private MobileTaskCompletionReconciliationService reconciliationService;
	private MobileUserService userService;
	private MobileDocumentService documentService;
	private MobilePmsDashboardService dashboardService;
	private MobilePmsDeliveryService deliveryService;
	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		jwtService = new JwtService(TEST_SECRET, 60_000L);
		pmsService = mock(MobilePmsService.class);
		reconciliationService = mock(MobileTaskCompletionReconciliationService.class);
		userService = mock(MobileUserService.class);
		documentService = mock(MobileDocumentService.class);
		dashboardService = mock(MobilePmsDashboardService.class);
		deliveryService = mock(MobilePmsDeliveryService.class);

		mockMvc = MockMvcBuilders.standaloneSetup(
				new MobileProjectController(pmsService),
				new MobileTaskController(pmsService, reconciliationService),
				new MobileUserController(userService),
				new MobileDocumentController(documentService),
				new MobilePmsDashboardController(dashboardService),
				new MobilePmsDeliveryController(deliveryService))
				.setControllerAdvice(new MobileApiExceptionHandler())
				.addInterceptors(new JwtAuthInterceptor(jwtService))
				.build();
	}

	@Test
	void projectTaskContractsForwardStableIdsAndConcurrencyHeaders() throws Exception {
		Map<String, Object> task = new LinkedHashMap<>();
		task.put("id", 9012);
		task.put("reference", "TSK-9012");
		task.put("projectId", 84);
		task.put("revision", 1);
		when(pmsService.createTask(any(MobileCreateTaskRequest.class), any(), eq("create-once"))).thenReturn(task);

		mockMvc.perform(post("/api/mobile/tasks")
				.header("Authorization", tokenFor("pm1", "Head_Projects"))
				.header("Idempotency-Key", "create-once")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"projectId\":84,\"assigneeId\":217,\"teamLeadId\":105,\"managerId\":108,\"dueAt\":\"2026-12-18T18:00:00+05:30\",\"module\":\"VPN failover\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").value(9012))
				.andExpect(jsonPath("$.reference").value("TSK-9012"));
		ArgumentCaptor<MobileCreateTaskRequest> createCaptor = ArgumentCaptor.forClass(MobileCreateTaskRequest.class);
		verify(pmsService).createTask(createCaptor.capture(), any(), eq("create-once"));
		org.junit.jupiter.api.Assertions.assertEquals("105", createCaptor.getValue().getTeamLeadId());
		org.junit.jupiter.api.Assertions.assertEquals("108", createCaptor.getValue().getManagerId());

		mockMvc.perform(get("/api/mobile/tasks/assign-options")
				.param("projectId", "84")
				.param("q", "dev")
				.header("Authorization", tokenFor("pm1", "Head_Projects")))
				.andExpect(status().isOk());
		verify(pmsService).getAssignOptions(any(), eq("dev"), eq(84));

		mockMvc.perform(post("/api/mobile/tasks/9012/complete")
				.header("Authorization", tokenFor("pm1", "Head_Projects"))
				.header("If-Match", "W/\"7\""))
				.andExpect(status().isOk());
		verify(pmsService).completeTask(eq(9012), any(), eq(7L));
	}

	@Test
	void directReportsRouteForwardsPagingAndSearch() throws Exception {
		Map<String, Object> reports = new LinkedHashMap<>();
		reports.put("directReportCount", 3);
		reports.put("employees", Collections.emptyList());
		reports.put("nextCursor", null);
		when(userService.getDirectReports(any(), eq("an"), eq("200"), eq(20))).thenReturn(reports);

		mockMvc.perform(get("/api/mobile/users/me/direct-reports")
				.param("q", "an").param("cursor", "200").param("limit", "20")
				.header("Authorization", tokenFor("manager", "Manager")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.directReportCount").value(3));
		verify(userService).getDirectReports(any(), eq("an"), eq("200"), eq(20));
	}

	@Test
	void projectTaskListSupportsStableCursorPaging() throws Exception {
		Map<String, Object> page = new LinkedHashMap<>();
		page.put("items", Collections.emptyList());
		page.put("nextCursor", "9012");
		when(pmsService.getProjectTasksPage(eq(84), eq("9012"), eq(25), any())).thenReturn(page);

		mockMvc.perform(get("/api/mobile/projects/84/tasks")
				.param("cursor", "9012").param("limit", "25")
				.header("Authorization", tokenFor("pm1", "Head_Projects")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.nextCursor").value("9012"));
		verify(pmsService).getProjectTasksPage(eq(84), eq("9012"), eq(25), any());
	}

	private String tokenFor(String username, String role) {
		return "Bearer " + jwtService.generateToken(new MobileUserClaims(
				username, username + " Name", role, "Velox", "vspl",
				role, "Vashi", "PMS", "Delivery", Arrays.asList("Home")));
	}

	@Test
	void completionRoutesRequireAuthenticationAndARequestKey() throws Exception {
		when(pmsService.advanceCompletion(eq(17), eq("0"), eq("submit-key"), eq("submit"), eq(null), any()))
				.thenReturn(Map.of("completion", Map.of("stage", "LEAD_REVIEW", "revision", "1")));
		when(pmsService.getCompletionReviews(any(), eq("18")))
				.thenReturn(Map.of("items", Collections.emptyList()));
		mockMvc.perform(get("/api/mobile/tasks/completion-reviews"))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/mobile/tasks/completion-reviews?after=18")
				.header("Authorization", tokenFor("lead1", "Team Lead")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items").isArray());
		mockMvc.perform(post("/api/mobile/tasks/17/completion/submit")
				.header("Authorization", tokenFor("dev1", "Developer"))
				.contentType(MediaType.APPLICATION_JSON).content("{\"revision\":\"0\"}"))
				.andExpect(status().isBadRequest());
		mockMvc.perform(post("/api/mobile/tasks/17/completion/submit")
				.header("Authorization", tokenFor("dev1", "Developer"))
				.header("Idempotency-Key", "submit-key")
				.contentType(MediaType.APPLICATION_JSON).content("{\"revision\":\"0\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.completion.stage").value("LEAD_REVIEW"));
		mockMvc.perform(post("/api/mobile/tasks/17/completion/decision")
				.header("Authorization", tokenFor("dev1", "Developer"))
				.header("Idempotency-Key", "invalid-key")
				.contentType(MediaType.APPLICATION_JSON).content("{\"revision\":\"1\",\"decision\":\"submit\"}"))
				.andExpect(status().isBadRequest());

		when(reconciliationService.reconcileOpenTasks(eq("Velox"), eq(true), eq(Collections.singletonList(99)), eq(Collections.emptyList())))
				.thenReturn(Map.of("dryRun", true, "enrolledCount", 0, "wouldEnrollCount", 1));
		mockMvc.perform(post("/api/mobile/tasks/completion-reconcile"))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(post("/api/mobile/tasks/completion-reconcile")
				.header("Authorization", tokenFor("pm1", "Head_Projects")))
				.andExpect(status().isForbidden());
		mockMvc.perform(post("/api/mobile/tasks/completion-reconcile")
				.header("Authorization", tokenFor("admin1", "Admin"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"dryRun\":true,\"excludeTaskIds\":[99]}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.dryRun").value(true))
				.andExpect(jsonPath("$.wouldEnrollCount").value(1));

		when(reconciliationService.repairEscalatedOpenTasks(eq("Velox"), eq(true), eq(Collections.singletonList(50)), any()))
				.thenReturn(Map.of("dryRun", true, "repairedCount", 0, "wouldRepairCount", 1, "unresolvedCount", 0));
		mockMvc.perform(post("/api/mobile/tasks/completion-repair"))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(post("/api/mobile/tasks/completion-repair")
				.header("Authorization", tokenFor("dev1", "Developer")))
				.andExpect(status().isForbidden());
		mockMvc.perform(post("/api/mobile/tasks/completion-repair")
				.header("Authorization", tokenFor("admin1", "Admin"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"dryRun\":true,\"taskIds\":[50]}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.dryRun").value(true))
				.andExpect(jsonPath("$.wouldRepairCount").value(1));

		when(pmsService.designateCompletionReviewer(eq(53), eq(9), eq("Ops override"), any()))
				.thenReturn(Map.of("completion", Map.of("stage", "OPEN", "canSubmit", true, "managerRequired", true)));
		mockMvc.perform(post("/api/mobile/tasks/53/completion/reviewer")
				.header("Authorization", tokenFor("dev1", "Developer"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"managerId\":9}"))
				.andExpect(status().isForbidden());
		mockMvc.perform(post("/api/mobile/tasks/53/completion/reviewer")
				.header("Authorization", tokenFor("admin1", "Admin"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"managerId\":9,\"reason\":\"Ops override\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.completion.canSubmit").value(true));
	}

	@Test
	void projectCatalogTeamsAndTimesheetsWork() throws Exception {
		Map<String, Object> catalogEntry = new LinkedHashMap<>();
		catalogEntry.put("id", 5);
		catalogEntry.put("projectName", "SOC Rollout");
		when(pmsService.createProjectCatalog(any(), any())).thenReturn(catalogEntry);

		mockMvc.perform(post("/api/mobile/projects/catalog")
				.header("Authorization", tokenFor("pm1", "Head_Projects"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"productSuit\":\"SIEM\",\"securitySolution\":\"QRadar\",\"projectName\":\"SOC Rollout\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.projectName").value("SOC Rollout"));

		Map<String, Object> progress = new LinkedHashMap<>();
		progress.put("id", 11);
		progress.put("taskId", "ACME-1");
		progress.put("note", "Configured collectors");
		when(pmsService.submitTimesheet(any(), any())).thenReturn(progress);

		mockMvc.perform(post("/api/mobile/tasks/timesheets")
				.header("Authorization", tokenFor("dev1", "Developer"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"taskId\":\"ACME-1\",\"progress\":\"Configured collectors\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.taskId").value("ACME-1"));
	}

	@Test
	void documentsCreateSiReviewAndKickoffStatusUpdate() throws Exception {
		Map<String, Object> rd = new LinkedHashMap<>();
		rd.put("id", 7);
		rd.put("rdId", "RD-7");
		rd.put("status", "RD Pending For Approval");
		when(documentService.createRequirement(any(), any())).thenReturn(rd);

		mockMvc.perform(post("/api/mobile/documents/requirements")
				.header("Authorization", tokenFor("impl1", "Implementor"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"poNumber\":\"PO-101\",\"productSuit\":\"SIEM\",\"securityTool\":\"Splunk\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.rdId").value("RD-7"));

		Map<String, Object> kom = new LinkedHashMap<>();
		kom.put("id", 3);
		kom.put("status", "Completed");
		when(documentService.updateKickoffStatus(eq(3), any(), any())).thenReturn(kom);

		mockMvc.perform(patch("/api/mobile/documents/kickoffs/3/status")
				.header("Authorization", tokenFor("pm1", "Head_Projects"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"status\":\"Completed\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.status").value("Completed"));
	}

	@Test
	void pmsDashboardAnalyticsAndFeedback() throws Exception {
		Map<String, Object> dash = new LinkedHashMap<>();
		dash.put("totalProjects", 6);
		dash.put("delayedTasks", 2);
		when(dashboardService.getDashboard(any())).thenReturn(dash);
		when(dashboardService.getTopPerformers(any(), eq(10))).thenReturn(Collections.emptyList());

		mockMvc.perform(get("/api/mobile/pms/dashboard")
				.header("Authorization", tokenFor("pm1", "Head_Projects")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.totalProjects").value(6));

		mockMvc.perform(get("/api/mobile/pms/performers")
				.header("Authorization", tokenFor("dev1", "Developer")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.count").value(0));
	}

	@Test
	void customizationComplianceAndRfpTaskLifecycle() throws Exception {
		Map<String, Object> custom = new LinkedHashMap<>();
		custom.put("id", 9);
		custom.put("status", "Reopen");
		when(deliveryService.testCustomizationTask(eq(9), any(), any())).thenReturn(custom);

		mockMvc.perform(post("/api/mobile/pms/customization-tasks/9/test")
				.header("Authorization", tokenFor("qa1", "Tester"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"fail\",\"reason\":\"Parser exception on null header\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.status").value("Reopen"));

		when(deliveryService.deleteComplianceUpload(eq(4), any()))
				.thenThrow(new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", "Unauthorized"));
		mockMvc.perform(delete("/api/mobile/pms/compliance/4")
				.header("Authorization", tokenFor("u1", "User")))
				.andExpect(status().isForbidden());

		Map<String, Object> rfp = new LinkedHashMap<>();
		rfp.put("id", 12);
		rfp.put("reviseDateStatus", "Pending for approval");
		when(deliveryService.reviseRfpDate(eq(12), any(), any())).thenReturn(rfp);

		mockMvc.perform(post("/api/mobile/pms/rfp-tasks/12/revise-date")
				.header("Authorization", tokenFor("dev1", "Developer"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"revisedDate\":\"20-12-2026\",\"reason\":\"Waiting on customer VPN\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.reviseDateStatus").value("Pending for approval"));
	}

	@Test
	void pmsTaskReportsAllowAdminMdPmAndTeamLeadAndBlockOthers() throws Exception {
		Map<String, Object> todayReport = new LinkedHashMap<>();
		todayReport.put("reportType", "today");
		todayReport.put("total", 3);
		when(dashboardService.getTodayTaskReport(any(), eq("assignDate"), eq("Pending"), eq("Ravi"), eq("Acme"), eq(4)))
				.thenReturn(todayReport);

		for (String[] caller : new String[][] {
				{ "admin1", "Admin" },
				{ "md1", "MD" },
				{ "pm1", "Project Manager" },
				{ "lead1", "Team Lead" }
		}) {
			mockMvc.perform(get("/api/mobile/pms/reports/today")
					.param("dateBy", "assignDate")
					.param("status", "Pending")
					.param("developer", "Ravi")
					.param("customer", "Acme")
					.param("projectId", "4")
					.header("Authorization", tokenFor(caller[0], caller[1])))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.status").value("success"))
					.andExpect(jsonPath("$.data.reportType").value("today"))
					.andExpect(jsonPath("$.data.total").value(3));
		}

		when(dashboardService.getTodayTaskReport(argThat(user -> user != null
				&& "dev1".equals(user.getUsername())), any(), any(), any(), any(), any()))
				.thenThrow(new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", "Unauthorized"));
		mockMvc.perform(get("/api/mobile/pms/reports/today")
				.header("Authorization", tokenFor("dev1", "Developer")))
				.andExpect(status().isForbidden());

		Map<String, Object> rangeReport = new LinkedHashMap<>();
		rangeReport.put("reportType", "date-range");
		rangeReport.put("from", "2026-12-01");
		rangeReport.put("to", "2026-12-17");
		rangeReport.put("total", 5);
		when(dashboardService.getDateRangeTaskReport(any(), eq("2026-12-01"), eq("2026-12-17"),
				eq("dueDate"), eq(null), eq(null), eq(null), eq(null)))
				.thenReturn(rangeReport);

		for (String[] caller : new String[][] {
				{ "admin1", "Admin" },
				{ "md1", "MD" },
				{ "pm1", "Project Manager" },
				{ "lead1", "Team Lead" }
		}) {
			mockMvc.perform(get("/api/mobile/pms/reports/date-range")
					.param("from", "2026-12-01")
					.param("to", "2026-12-17")
					.param("dateBy", "dueDate")
					.header("Authorization", tokenFor(caller[0], caller[1])))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.status").value("success"))
					.andExpect(jsonPath("$.data.reportType").value("date-range"))
					.andExpect(jsonPath("$.data.total").value(5));
		}

		when(dashboardService.getDateRangeTaskReport(argThat(user -> user != null
				&& "dev1".equals(user.getUsername())), any(), any(), any(), any(), any(), any(), any()))
				.thenThrow(new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", "Unauthorized"));
		mockMvc.perform(get("/api/mobile/pms/reports/date-range")
				.param("from", "2026-12-01")
				.param("to", "2026-12-17")
				.header("Authorization", tokenFor("dev1", "Developer")))
				.andExpect(status().isForbidden());
	}
}
