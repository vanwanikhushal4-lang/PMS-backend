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
 * JWT-protected Helpdesk Service Request REST endpoints for end users, approvers, coordinators, and engineers.
 */
@RestController
@RequestMapping("/api/mobile/service-requests")
public class MobileServiceRequestController {

	private final MobileServiceRequestService srService;

	public MobileServiceRequestController(MobileServiceRequestService srService) {
		this.srService = srService;
	}

	@GetMapping
	public ResponseEntity<Map<String, Object>> list(
			@RequestParam(value = "status", required = false) String status,
			@RequestParam(value = "mine", required = false) Boolean mine,
			@RequestParam(value = "pendingApproval", required = false) Boolean pendingApproval,
			@RequestParam(value = "assignedToMe", required = false) Boolean assignedToMe,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okItems(srService.listServiceRequests(status, mine, pendingApproval, assignedToMe, user));
	}

	@GetMapping("/{id}")
	public ResponseEntity<Map<String, Object>> detail(
			@PathVariable("id") String id, HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okData(srService.getServiceRequestDetail(id, user));
	}

	@GetMapping("/{id}/sla")
	public ResponseEntity<Map<String, Object>> sla(
			@PathVariable("id") String id, HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okData(srService.getServiceRequestSla(id, user));
	}

	@PostMapping
	public ResponseEntity<Map<String, Object>> create(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return createdData("Service request created", srService.createServiceRequest(body, user));
	}

	@PostMapping("/{id}/approve")
	public ResponseEntity<Map<String, Object>> approve(
			@PathVariable("id") String id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okMessage("Approval decision saved", srService.decideApproval(id, body, user));
	}

	@PostMapping("/{id}/assign")
	public ResponseEntity<Map<String, Object>> assign(
			@PathVariable("id") String id,
			@RequestBody MobileAssignTicketRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okMessage("Service request assigned", srService.assignServiceRequest(id, body, user));
	}

	@PostMapping("/{id}/resolve")
	public ResponseEntity<Map<String, Object>> resolve(
			@PathVariable("id") String id,
			@RequestBody MobileResolveTicketRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okMessage("Service request updated", srService.resolveOrUpdateServiceRequest(id, body, user));
	}

	@PostMapping("/{id}/close")
	public ResponseEntity<Map<String, Object>> close(
			@PathVariable("id") String id,
			@RequestBody(required = false) MobileCloseTicketRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okMessage("Service request closed", srService.closeOrReopenServiceRequest(id, false, body, user));
	}

	@PostMapping("/{id}/reopen")
	public ResponseEntity<Map<String, Object>> reopen(
			@PathVariable("id") String id,
			@RequestBody(required = false) MobileCloseTicketRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okMessage("Service request reopened", srService.closeOrReopenServiceRequest(id, true, body, user));
	}

	@PostMapping("/{id}/comment")
	public ResponseEntity<Map<String, Object>> comment(
			@PathVariable("id") String id,
			@RequestBody MobileTicketCommentRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okMessage("Comment added", srService.addComment(id, body, user));
	}
}
