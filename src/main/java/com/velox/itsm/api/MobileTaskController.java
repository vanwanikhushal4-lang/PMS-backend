package com.velox.itsm.api;

import java.util.List;
import java.util.Map;

import javax.servlet.http.HttpServletRequest;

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

	public MobileTaskController(MobilePmsService pmsService) {
		this.pmsService = pmsService;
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
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(pmsService.getAssignOptions(user, query));
	}

	@PostMapping
	public ResponseEntity<Map<String, Object>> create(
			@RequestBody MobileCreateTaskRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.status(HttpStatus.CREATED)
				.cacheControl(CacheControl.noStore())
				.body(pmsService.createTask(body, user));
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
		return noStore(pmsService.addWorkLog(taskId, note, user));
	}

	@GetMapping("/completion-reviews")
	public ResponseEntity<Map<String, Object>> completionReviews(@RequestParam(required = false) String after,
			HttpServletRequest request) {
		return noStore(pmsService.getCompletionReviews(JwtAuthInterceptor.requireUser(request), after));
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
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(pmsService.completeTask(taskId, user));
	}

	@PostMapping("/{id}/reassign")
	public ResponseEntity<Map<String, Object>> reassign(
			@PathVariable("id") int taskId,
			@RequestBody MobileReassignTaskRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		String assignedTo = body == null ? null : body.getAssignedTo();
		return noStore(pmsService.reassignTask(taskId, assignedTo, user));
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
		return noStore(pmsService.requestDateRevision(taskId, body, user));
	}

	@PostMapping("/{id}/date-approve")
	public ResponseEntity<Map<String, Object>> approveOrRejectDate(
			@PathVariable("id") int taskId,
			@RequestBody(required = false) MobileDateDecisionRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(pmsService.decideDateRevision(taskId, body, user));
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
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okData(pmsService.updateTaskStatus(taskId, body, user));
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
}
