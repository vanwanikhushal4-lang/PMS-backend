package com.velox.itsm.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * JWT-protected My Work REST endpoints backed by scm7 DaywiseTask data.
 */
@RestController
@RequestMapping("/api/mobile/tasks")
public class MobileTaskController {

	private final MobilePmsService pmsService;
	private final MobileTaskCompletionReconciliationService reconciliationService;

	public MobileTaskController(MobilePmsService pmsService) {
		this(pmsService, null);
	}

	@Autowired
	public MobileTaskController(MobilePmsService pmsService,
			MobileTaskCompletionReconciliationService reconciliationService) {
		this.pmsService = pmsService;
		this.reconciliationService = reconciliationService;
	}

	@GetMapping("/assigned-to-me")
	public ResponseEntity<List<Map<String, Object>>> assignedToMe(HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(pmsService.getAssignedToMe(user));
	}

	@GetMapping("/assigned-by-me")
	public ResponseEntity<List<Map<String, Object>>> assignedByMe(HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(pmsService.getAssignedByMe(user));
	}

	@GetMapping("/completed")
	public ResponseEntity<List<Map<String, Object>>> completed(HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(pmsService.getCompletedTasks(user));
	}

	@GetMapping("/assign-options")
	public ResponseEntity<Map<String, Object>> assignOptions(
			@RequestParam(value = "q", required = false) String query,
			@RequestParam(value = "projectId", required = false) Integer projectId,
			@RequestParam(value = "scope", required = false) String scope,
			@RequestParam(value = "after", required = false) String after,
			@RequestParam(value = "taskId", required = false) Integer taskId,
			@RequestParam(value = "customer", required = false) String customer,
			@RequestParam(value = "productSuit", required = false) String productSuit,
			@RequestParam(value = "productTool", required = false) String productTool,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		if (scope == null && after == null && taskId == null) {
			return noStore(pmsService.getAssignOptions(user, query, projectId));
		}
		return noStore(pmsService.getAssignOptions(user, query, projectId, scope, after, taskId));
	}

	@PostMapping
	public ResponseEntity<Map<String, Object>> create(
			@RequestBody MobileCreateTaskRequest body,
			@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.status(HttpStatus.CREATED)
				.cacheControl(CacheControl.noStore())
				.body(pmsService.createTask(body, user, idempotencyKey));
	}

	@GetMapping("/date-requests")
	public ResponseEntity<List<Map<String, Object>>> dateRequests(
			@RequestParam(value = "scope", required = false) String scope,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(pmsService.getDateRequests(user, scope));
	}

	@GetMapping("/{id}")
	public ResponseEntity<Map<String, Object>> detail(
			@PathVariable("id") int taskId,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(pmsService.getTaskDetail(taskId, user));
	}

	@PostMapping("/{id}/progress")
	public ResponseEntity<Map<String, Object>> addWorkLog(
			@PathVariable("id") int taskId,
			@RequestBody MobileWorkLogRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		String note = body == null ? null : body.getNote();
		Long revision = body == null ? null : body.getRevision();
		return noStore(pmsService.addWorkLog(taskId, note, user, revision));
	}

	@GetMapping("/completion-reviews")
	public ResponseEntity<Map<String, Object>> completionReviews(@RequestParam(required = false) String after,
			HttpServletRequest request) {
		return noStore(pmsService.getCompletionReviews(JwtAuthInterceptor.requireUser(request), after));
	}

	@PostMapping("/completion-reconcile")
	public ResponseEntity<Map<String, Object>> reconcileCompletions(
			@RequestBody(required = false) Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims admin = MobileRoleGuard.requireAdmin(request);
		if (reconciliationService == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "not_found",
					"Task completion reconciliation is unavailable");
		}
		boolean dryRun = body != null && Boolean.TRUE.equals(body.get("dryRun"));
		List<Integer> excludeTaskIds = parseOptionalIdList(body == null ? null : body.get("excludeTaskIds"), "excludeTaskIds");
		List<Integer> taskIds = parseOptionalIdList(body == null ? null : body.get("taskIds"), "taskIds");
		Map<String, Object> result = reconciliationService.reconcileOpenTasks(
				admin.getCompany(), dryRun, excludeTaskIds, taskIds);
		if (body != null && Boolean.TRUE.equals(body.get("repairEscalated"))) {
			Map<String, Object> mutable = new java.util.LinkedHashMap<>(result);
			mutable.put("repair", reconciliationService.repairEscalatedOpenTasks(
					admin.getCompany(), dryRun, taskIds, admin));
			return noStore(mutable);
		}
		return noStore(result);
	}

	@PostMapping("/completion-repair")
	public ResponseEntity<Map<String, Object>> repairEscalatedCompletions(
			@RequestBody(required = false) Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims operator = MobileRoleGuard.requireAnyRole(request, "Admin", "MD");
		if (reconciliationService == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "not_found",
					"Task completion repair is unavailable");
		}
		boolean dryRun = body != null && Boolean.TRUE.equals(body.get("dryRun"));
		List<Integer> taskIds = parseOptionalIdList(body == null ? null : body.get("taskIds"), "taskIds");
		return noStore(reconciliationService.repairEscalatedOpenTasks(
				operator.getCompany(), dryRun, taskIds, operator));
	}

	@PostMapping("/{id}/completion/reviewer")
	public ResponseEntity<Map<String, Object>> designateCompletionReviewer(
			@PathVariable("id") int taskId,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims operator = MobileRoleGuard.requireAnyRole(request, "Admin", "MD");
		Integer reviewerId = parseOptionalInt(body == null ? null : body.get("managerId"));
		if (reviewerId == null) {
			reviewerId = parseOptionalInt(body == null ? null : body.get("reviewerId"));
		}
		Object rawReason = body == null ? null : (body.get("reason") != null ? body.get("reason") : body.get("note"));
		String reason = rawReason == null ? null : rawReason.toString();
		return noStore(pmsService.designateCompletionReviewer(taskId, reviewerId, reason, operator));
	}

	@PostMapping("/{id}/completion/submit")
	public ResponseEntity<Map<String, Object>> submitCompletion(@PathVariable("id") int taskId,
			@RequestHeader("Idempotency-Key") String requestKey, @RequestBody Map<String, String> body,
			HttpServletRequest request) {
		return noStore(pmsService.advanceCompletion(taskId, body.get("revision"), requestKey,
				"submit", null, JwtAuthInterceptor.requireUser(request)));
	}

	@PostMapping("/{id}/completion/decision")
	public ResponseEntity<Map<String, Object>> decideCompletion(@PathVariable("id") int taskId,
			@RequestHeader("Idempotency-Key") String requestKey, @RequestBody Map<String, String> body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		String decision = body.get("decision");
		if (!"approve".equals(decision) && !"return".equals(decision)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Use approve or return");
		}
		return noStore(pmsService.advanceCompletion(taskId, body.get("revision"), requestKey,
				decision, body.get("note"), user));
	}

	@PostMapping("/{id}/complete")
	public ResponseEntity<Map<String, Object>> complete(
			@PathVariable("id") int taskId,
			@RequestHeader(value = "If-Match", required = false) String ifMatch,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(pmsService.completeTask(taskId, user, parseRevision(ifMatch)));
	}

	@PostMapping("/{id}/reassign")
	public ResponseEntity<Map<String, Object>> reassign(
			@PathVariable("id") int taskId,
			@RequestBody MobileReassignTaskRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		String assignedTo = body == null ? null : body.getAssignedTo();
		String assigneeId = body == null ? null : body.getAssigneeId();
		Long revision = body == null ? null : body.getRevision();
		return noStore(pmsService.reassignTask(taskId, assignedTo, assigneeId, user, revision));
	}

	@GetMapping("/{id}/date-history")
	public ResponseEntity<Map<String, Object>> dateHistory(
			@PathVariable("id") int taskId,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(pmsService.getDateHistory(taskId, user));
	}

	@PostMapping("/{id}/date-request")
	public ResponseEntity<Map<String, Object>> requestDate(
			@PathVariable("id") int taskId,
			@RequestBody MobileDateRequestDto body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(pmsService.requestDateRevision(taskId, body, user,
				body == null ? null : body.getRevision()));
	}

	@PostMapping("/{id}/date-approve")
	public ResponseEntity<Map<String, Object>> approveOrRejectDate(
			@PathVariable("id") int taskId,
			@RequestBody(required = false) MobileDateDecisionRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(pmsService.decideDateRevision(taskId, body, user,
				body == null ? null : body.getRevision()));
	}

	@GetMapping("/main-tasks")
	public ResponseEntity<Map<String, Object>> listMainTasks(
			@RequestParam(value = "tNo", required = false) String tNo,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okItems(pmsService.listMainTasks(tNo, user));
	}

	@PostMapping("/main-tasks")
	public ResponseEntity<Map<String, Object>> createMainTask(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.createdData("Main task created", pmsService.createMainTask(body, user));
	}

	@GetMapping("/timesheets")
	public ResponseEntity<Map<String, Object>> listTimesheets(
			@RequestParam(value = "scope", required = false) String scope,
			@RequestParam(value = "date", required = false) String date,
			@RequestParam(value = "taskId", required = false) String taskId,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okItems(pmsService.listTimesheets(user, scope, date, taskId));
	}

	@PostMapping("/timesheets")
	public ResponseEntity<Map<String, Object>> submitTimesheet(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.createdData("Progress logged", pmsService.submitTimesheet(body, user));
	}

	@PatchMapping("/{id}/status")
	public ResponseEntity<Map<String, Object>> updateStatus(
			@PathVariable("id") int taskId,
			@RequestBody Map<String, Object> body,
			@RequestHeader(value = "If-Match", required = false) String ifMatch,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okData(pmsService.updateTaskStatus(taskId, body, user, parseRevision(ifMatch)));
	}

	@PostMapping("/bulk-date-request")
	public ResponseEntity<Map<String, Object>> bulkRequestDate(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okData(pmsService.bulkRequestDateRevision(body, user));
	}

	@PostMapping("/bulk-date-approve")
	public ResponseEntity<Map<String, Object>> bulkApproveDate(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okData(pmsService.bulkDecideDateRevision(body, user));
	}

	@DeleteMapping("/{id}")
	public ResponseEntity<Map<String, Object>> delete(
			@PathVariable("id") int taskId,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okMessage("Task deleted", pmsService.deleteTask(taskId, user));
	}

	private static <T> ResponseEntity<T> noStore(T body) {
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(body);
	}

	private static Integer parseOptionalInt(Object raw) {
		if (raw == null) {
			return null;
		}
		if (raw instanceof Number) {
			return ((Number) raw).intValue();
		}
		String trimmed = raw.toString().trim();
		if (trimmed.isEmpty()) {
			return null;
		}
		try {
			return Integer.valueOf(trimmed);
		} catch (NumberFormatException ex) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Reviewer ID must be an integer");
		}
	}

	private static List<Integer> parseOptionalIdList(Object raw, String field) {
		if (raw == null) {
			return List.of();
		}
		if (!(raw instanceof List<?>)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", field + " must be a list of integers");
		}
		List<?> items = (List<?>) raw;
		List<Integer> ids = new ArrayList<>(items.size());
		for (Object item : items) {
			if (item instanceof Number) {
				ids.add(((Number) item).intValue());
			} else if (item != null) {
				try {
					ids.add(Integer.valueOf(item.toString().trim()));
				} catch (NumberFormatException ex) {
					throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
							field + " must contain valid integers");
				}
			}
		}
		return ids;
	}

	private static Long parseRevision(String value) {
		if (value == null || value.trim().isEmpty()) return null;
		String normalized = value.trim().replace("\"", "");
		if (normalized.startsWith("W/")) normalized = normalized.substring(2);
		try { return Long.valueOf(normalized); }
		catch (NumberFormatException ex) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_revision", "If-Match must contain a numeric revision");
		}
	}
}
