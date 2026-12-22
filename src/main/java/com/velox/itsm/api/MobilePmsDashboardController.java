package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.createdData;
import static com.velox.itsm.api.MobileApiResponses.okData;
import static com.velox.itsm.api.MobileApiResponses.okItems;
import static com.velox.itsm.api.MobileRoleGuard.requireAuthenticated;
import static com.velox.itsm.api.MobileRoleGuard.requirePmsReportAccess;

import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * JWT-protected PMS analytics, delayed/on-hold tracking, handover tasks, and feedback endpoints.
 */
@RestController
@RequestMapping("/api/mobile/pms")
public class MobilePmsDashboardController {

	private final MobilePmsDashboardService pmsDashboardService;

	public MobilePmsDashboardController(MobilePmsDashboardService pmsDashboardService) {
		this.pmsDashboardService = pmsDashboardService;
	}

	@GetMapping("/dashboard")
	public ResponseEntity<Map<String, Object>> dashboard(HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(pmsDashboardService.getDashboard(user));
	}

	@GetMapping("/charts")
	public ResponseEntity<Map<String, Object>> charts(HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(pmsDashboardService.getCharts(user));
	}

	@GetMapping("/delayed-tasks")
	public ResponseEntity<Map<String, Object>> delayedTasks(
			@RequestParam(value = "customer", required = false) String customer,
			@RequestParam(value = "manager", required = false) String manager,
			@RequestParam(value = "teamLeader", required = false) String teamLeader,
			@RequestParam(value = "developer", required = false) String developer,
			@RequestParam(value = "functionName", required = false) String functionName,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(pmsDashboardService.getDelayedTasks(
				user, customer, manager, teamLeader, developer, functionName));
	}

	@GetMapping("/on-hold-tasks")
	public ResponseEntity<Map<String, Object>> onHoldTasks(
			@RequestParam(value = "customer", required = false) String customer,
			@RequestParam(value = "manager", required = false) String manager,
			@RequestParam(value = "teamLeader", required = false) String teamLeader,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(pmsDashboardService.getOnHoldTasks(user, customer, manager, teamLeader));
	}

	@GetMapping("/performers")
	public ResponseEntity<Map<String, Object>> performers(
			@RequestParam(value = "limit", defaultValue = "10") int limit,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(pmsDashboardService.getTopPerformers(user, limit));
	}

	@GetMapping("/notifications")
	public ResponseEntity<Map<String, Object>> notifications(HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(pmsDashboardService.getNotifications(user));
	}

	@GetMapping("/reports/today")
	public ResponseEntity<Map<String, Object>> todayReport(
			@RequestParam(value = "dateBy", required = false) String dateBy,
			@RequestParam(value = "status", required = false) String status,
			@RequestParam(value = "developer", required = false) String developer,
			@RequestParam(value = "customer", required = false) String customer,
			@RequestParam(value = "projectId", required = false) Integer projectId,
			HttpServletRequest request) {
		MobileUserClaims viewer = requirePmsReportAccess(request);
		return okData(pmsDashboardService.getTodayTaskReport(
				viewer, dateBy, status, developer, customer, projectId));
	}

	@GetMapping("/reports/task-chart")
	public ResponseEntity<Map<String, Object>> taskChart(HttpServletRequest request) {
		return okData(pmsDashboardService.getTaskChart(MobileRoleGuard.requireAdmin(request)));
	}

	@GetMapping("/reports/date-range")
	public ResponseEntity<Map<String, Object>> dateRangeReport(
			@RequestParam(value = "from", required = false) String from,
			@RequestParam(value = "to", required = false) String to,
			@RequestParam(value = "dateBy", required = false) String dateBy,
			@RequestParam(value = "status", required = false) String status,
			@RequestParam(value = "developer", required = false) String developer,
			@RequestParam(value = "customer", required = false) String customer,
			@RequestParam(value = "projectId", required = false) Integer projectId,
			HttpServletRequest request) {
		MobileUserClaims viewer = requirePmsReportAccess(request);
		return okData(pmsDashboardService.getDateRangeTaskReport(
				viewer, from, to, dateBy, status, developer, customer, projectId));
	}

	@GetMapping("/assign-tasks")
	public ResponseEntity<Map<String, Object>> listAssignTasks(
			@RequestParam(value = "poNumber", required = false) String poNumber,
			@RequestParam(value = "customerName", required = false) String customerName,
			HttpServletRequest request) {
		requireAuthenticated(request);
		return okItems(pmsDashboardService.listAssignTasks(poNumber, customerName));
	}

	@PostMapping("/assign-tasks")
	public ResponseEntity<Map<String, Object>> createAssignTask(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("PO handover task saved", pmsDashboardService.createAssignTask(body, user));
	}

	@GetMapping("/feedback/team")
	public ResponseEntity<Map<String, Object>> listTeamFeedback(HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(pmsDashboardService.listTeamFeedback(user));
	}

	@PostMapping("/feedback/team")
	public ResponseEntity<Map<String, Object>> createTeamFeedback(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Team feedback submitted", pmsDashboardService.createTeamFeedback(body, user));
	}

	@GetMapping("/feedback/client")
	public ResponseEntity<Map<String, Object>> listClientFeedback(
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		requireAuthenticated(request);
		return okItems(pmsDashboardService.listClientFeedback(status));
	}

	@PostMapping("/feedback/client")
	public ResponseEntity<Map<String, Object>> createClientFeedback(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Client feedback submitted", pmsDashboardService.createClientFeedback(body, user));
	}

	@PatchMapping("/feedback/client/{id}")
	public ResponseEntity<Map<String, Object>> updateClientFeedback(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(pmsDashboardService.updateClientFeedback(id, body, user));
	}
}
