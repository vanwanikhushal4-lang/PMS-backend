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
 * JWT-protected REST endpoints for Requirement Documents, Understanding Documents, and Kickoff Meetings.
 */
@RestController
@RequestMapping("/api/mobile/documents")
public class MobileDocumentController {

	private final MobileDocumentService documentService;

	public MobileDocumentController(MobileDocumentService documentService) {
		this.documentService = documentService;
	}

	@GetMapping("/requirements")
	public ResponseEntity<List<Map<String, Object>>> listRequirements(
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(documentService.listRequirements(status, user));
	}

	@GetMapping("/requirements/{id}")
	public ResponseEntity<Map<String, Object>> getRequirement(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		JwtAuthInterceptor.requireUser(request);
		return noStore(documentService.getRequirement(id));
	}

	@PostMapping("/requirements/{id}/review")
	public ResponseEntity<Map<String, Object>> reviewRequirement(
			@PathVariable("id") int id,
			@RequestBody MobileDocumentReviewRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(documentService.reviewRequirement(id, body, user));
	}

	@GetMapping("/understandings")
	public ResponseEntity<List<Map<String, Object>>> listUnderstandings(
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(documentService.listUnderstandings(status, user));
	}

	@GetMapping("/understandings/{id}")
	public ResponseEntity<Map<String, Object>> getUnderstanding(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		JwtAuthInterceptor.requireUser(request);
		return noStore(documentService.getUnderstanding(id));
	}

	@PostMapping("/understandings/{id}/review")
	public ResponseEntity<Map<String, Object>> reviewUnderstanding(
			@PathVariable("id") int id,
			@RequestBody MobileDocumentReviewRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(documentService.reviewUnderstanding(id, body, user));
	}

	@GetMapping("/kickoffs")
	public ResponseEntity<List<Map<String, Object>>> listKickoffs(
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		JwtAuthInterceptor.requireUser(request);
		return noStore(documentService.listKickoffs(status));
	}

	@PostMapping("/kickoffs")
	public ResponseEntity<Map<String, Object>> scheduleKickoff(
			@RequestBody MobileKickoffRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.status(HttpStatus.CREATED)
				.cacheControl(CacheControl.noStore())
				.body(documentService.scheduleKickoff(body, user));
	}

	private static <T> ResponseEntity<T> noStore(T body) {
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(body);
	}
}
