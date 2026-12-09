package com.velox.itsm.api;

import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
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
 * JWT-protected Helpdesk ticket REST endpoints backed by scm7 TICKET and TICKET_TRACKING tables.
 */
@RestController
@RequestMapping("/api/mobile/tickets")
public class MobileTicketController {

	private final MobileTicketService ticketService;

	public MobileTicketController(MobileTicketService ticketService) {
		this.ticketService = ticketService;
	}

	@GetMapping
	public ResponseEntity<Map<String, Object>> list(
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(ticketService.listTickets(status, user));
	}

	@GetMapping("/assignees")
	public ResponseEntity<Map<String, Object>> assignees(
			@RequestParam(value = "q", required = false) String query,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(ticketService.getAssignees(user, query));
	}

	@GetMapping("/{id}")
	public ResponseEntity<Map<String, Object>> detail(
			@PathVariable("id") String id,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(ticketService.getTicketDetail(id, user));
	}

	@GetMapping("/{id}/sla")
	public ResponseEntity<Map<String, Object>> sla(
			@PathVariable("id") String id,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(ticketService.getTicketSlaAndEscalation(id, user));
	}

	@PostMapping
	public ResponseEntity<Map<String, Object>> create(
			@RequestBody MobileCreateTicketRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.status(HttpStatus.CREATED)
				.cacheControl(CacheControl.noStore())
				.body(ticketService.createTicket(body, user));
	}

	@PostMapping("/{id}/comment")
	public ResponseEntity<Map<String, Object>> comment(
			@PathVariable("id") String id,
			@RequestBody MobileTicketCommentRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(ticketService.addComment(id, body, user));
	}

	@PostMapping("/{id}/assign")
	public ResponseEntity<Map<String, Object>> assign(
			@PathVariable("id") String id,
			@RequestBody MobileAssignTicketRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(ticketService.assignTicket(id, body, user));
	}

	@PostMapping("/{id}/resolve")
	public ResponseEntity<Map<String, Object>> resolve(
			@PathVariable("id") String id,
			@RequestBody MobileResolveTicketRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(ticketService.resolveOrUpdateTicket(id, body, user));
	}

	@PostMapping("/{id}/close")
	public ResponseEntity<Map<String, Object>> close(
			@PathVariable("id") String id,
			@RequestBody(required = false) MobileCloseTicketRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(ticketService.closeTicket(id, body, user));
	}

	@PostMapping("/{id}/reopen")
	public ResponseEntity<Map<String, Object>> reopen(
			@PathVariable("id") String id,
			@RequestBody MobileReopenTicketRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(ticketService.reopenTicket(id, body, user));
	}

	@PatchMapping("/{id}/priority")
	public ResponseEntity<Map<String, Object>> updatePriority(
			@PathVariable("id") String id,
			@RequestBody MobileUpdateTicketPriorityRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(ticketService.updateTicketPriority(id, body, user));
	}

	@GetMapping("/{id}/activity")
	public ResponseEntity<Map<String, Object>> activity(
			@PathVariable("id") String id,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(ticketService.getTicketActivity(id, user));
	}
}
