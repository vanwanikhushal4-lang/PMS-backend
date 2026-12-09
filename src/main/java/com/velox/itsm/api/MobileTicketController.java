package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.createdData;
import static com.velox.itsm.api.MobileApiResponses.okItems;

import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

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

	@GetMapping("/assigned-to-me")
	public ResponseEntity<Map<String, Object>> assignedToMe(
			@RequestParam(value = "status", required = false) String status,
			@RequestParam(value = "vip", required = false) Boolean vip,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okItems(ticketService.listAssignedToMe(status, vip, user));
	}

	@GetMapping("/vip")
	public ResponseEntity<Map<String, Object>> vipTickets(
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okItems(ticketService.listVipTickets(status, user));
	}

	@PostMapping("/raise-on-behalf")
	public ResponseEntity<Map<String, Object>> raiseOnBehalf(
			@RequestParam("requesterUsername") String requesterUsername,
			@RequestBody MobileCreateTicketRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return createdData("Ticket created on behalf",
				ticketService.createTicketOnBehalf(requesterUsername, body, user));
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
			@RequestBody(required = false) MobileCloseTicketRequest body,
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

	@GetMapping("/{id}/activity-log")
	public ResponseEntity<Map<String, Object>> activityLog(
			@PathVariable("id") String id,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okItems(ticketService.getTicketActivityLog(id, user));
	}

	@PostMapping("/{id}/attachments")
	public ResponseEntity<Map<String, Object>> uploadAttachment(
			@PathVariable("id") String id,
			@RequestParam("file") MultipartFile file,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(ticketService.uploadTicketAttachment(id, file, user));
	}

	@GetMapping("/{id}/attachments")
	public ResponseEntity<InputStreamResource> downloadAttachment(
			@PathVariable("id") String id,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		MobileDocumentService.MobileFileResource resource = ticketService.downloadTicketAttachment(id, user);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.header(HttpHeaders.CONTENT_DISPOSITION,
						"attachment; filename=\"" + resource.getFilename() + "\"")
				.contentType(MediaType.APPLICATION_OCTET_STREAM)
				.contentLength(resource.getContentLength())
				.body(resource.getResource());
	}
}
