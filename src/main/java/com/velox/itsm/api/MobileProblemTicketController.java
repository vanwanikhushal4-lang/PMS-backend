package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.createdData;
import static com.velox.itsm.api.MobileApiResponses.okData;
import static com.velox.itsm.api.MobileApiResponses.okItems;
import static com.velox.itsm.api.MobileApiResponses.okMessage;

import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * JWT-protected Helpdesk Problem Ticket REST endpoints for support staff, coordinators, and managers.
 */
@RestController
@RequestMapping("/api/mobile/problems")
public class MobileProblemTicketController {

	private final MobileProblemTicketService problemService;

	public MobileProblemTicketController(MobileProblemTicketService problemService) {
		this.problemService = problemService;
	}

	@GetMapping
	public ResponseEntity<Map<String, Object>> list(
			@RequestParam(value = "status", required = false) String status,
			@RequestParam(value = "assignedToMe", required = false) Boolean assignedToMe,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okItems(problemService.listProblems(status, assignedToMe, user));
	}

	@GetMapping("/{id}")
	public ResponseEntity<Map<String, Object>> detail(
			@PathVariable("id") String id, HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okData(problemService.getProblemDetail(id, user));
	}

	@GetMapping("/{id}/sla")
	public ResponseEntity<Map<String, Object>> sla(
			@PathVariable("id") String id, HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okData(problemService.getProblemSla(id, user));
	}

	@PostMapping
	public ResponseEntity<Map<String, Object>> create(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return createdData("Problem ticket created", problemService.createProblem(body, user));
	}

	@PostMapping("/{id}/assign")
	public ResponseEntity<Map<String, Object>> assign(
			@PathVariable("id") String id,
			@RequestBody MobileAssignTicketRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okMessage("Problem ticket assigned", problemService.assignProblem(id, body, user));
	}

	@PostMapping("/{id}/rca")
	public ResponseEntity<Map<String, Object>> recordRca(
			@PathVariable("id") String id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okMessage("RCA recorded", problemService.recordRca(id, body, user));
	}

	@PostMapping("/{id}/fix")
	public ResponseEntity<Map<String, Object>> recordFix(
			@PathVariable("id") String id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okMessage("Fix in process recorded", problemService.recordFixInProcess(id, body, user));
	}

	@PostMapping("/{id}/resolve")
	public ResponseEntity<Map<String, Object>> resolve(
			@PathVariable("id") String id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okMessage("Problem ticket resolved", problemService.resolveProblem(id, body, user));
	}

	@PostMapping("/{id}/close")
	public ResponseEntity<Map<String, Object>> close(
			@PathVariable("id") String id,
			@RequestBody(required = false) MobileCloseTicketRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okMessage("Problem ticket closed", problemService.closeProblem(id, body, user));
	}

	@PostMapping("/{id}/comment")
	public ResponseEntity<Map<String, Object>> comment(
			@PathVariable("id") String id,
			@RequestBody MobileTicketCommentRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okMessage("Comment added", problemService.addComment(id, body, user));
	}
}
