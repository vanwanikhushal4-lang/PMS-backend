package com.velox.itsm.api;

import java.util.List;
import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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

	private static <T> ResponseEntity<T> noStore(T body) {
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(body);
	}
}
