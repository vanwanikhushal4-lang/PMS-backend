package com.velox.itsm.api;

import java.util.List;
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

	@PostMapping("/requirements")
	public ResponseEntity<Map<String, Object>> createRequirement(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.createdData(
				"Requirement document created", documentService.createRequirement(body, user));
	}

	@PostMapping("/requirements/{id}/review")
	public ResponseEntity<Map<String, Object>> reviewRequirement(
			@PathVariable("id") int id,
			@RequestBody MobileDocumentReviewRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(documentService.reviewRequirement(id, body, user));
	}

	@PostMapping("/requirements/{id}/si-review")
	public ResponseEntity<Map<String, Object>> siReviewRequirement(
			@PathVariable("id") int id,
			@RequestBody MobileDocumentReviewRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okData(documentService.siReviewRequirement(id, body, user));
	}

	@PostMapping("/requirements/{id}/files")
	public ResponseEntity<Map<String, Object>> uploadRequirementFile(
			@PathVariable("id") int id,
			@RequestParam(value = "slot", defaultValue = "rdUpload") String slot,
			@RequestParam("file") MultipartFile file,
			HttpServletRequest request) {
		JwtAuthInterceptor.requireUser(request);
		return noStore(documentService.uploadRequirementFile(id, slot, file));
	}

	@GetMapping("/requirements/{id}/files/{slot}")
	public ResponseEntity<InputStreamResource> downloadRequirementFile(
			@PathVariable("id") int id,
			@PathVariable("slot") String slot,
			HttpServletRequest request) {
		JwtAuthInterceptor.requireUser(request);
		return fileResponse(documentService.downloadRequirementFile(id, slot));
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

	@PostMapping("/understandings")
	public ResponseEntity<Map<String, Object>> createUnderstanding(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.createdData(
				"Understanding document created", documentService.createUnderstanding(body, user));
	}

	@PostMapping("/understandings/{id}/review")
	public ResponseEntity<Map<String, Object>> reviewUnderstanding(
			@PathVariable("id") int id,
			@RequestBody MobileDocumentReviewRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(documentService.reviewUnderstanding(id, body, user));
	}

	@PostMapping("/understandings/{id}/si-review")
	public ResponseEntity<Map<String, Object>> siReviewUnderstanding(
			@PathVariable("id") int id,
			@RequestBody MobileDocumentReviewRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okData(documentService.siReviewUnderstanding(id, body, user));
	}

	@PostMapping("/understandings/{id}/files")
	public ResponseEntity<Map<String, Object>> uploadUnderstandingFile(
			@PathVariable("id") int id,
			@RequestParam(value = "slot", defaultValue = "udFile") String slot,
			@RequestParam("file") MultipartFile file,
			HttpServletRequest request) {
		JwtAuthInterceptor.requireUser(request);
		return noStore(documentService.uploadUnderstandingFile(id, slot, file));
	}

	@GetMapping("/understandings/{id}/files/{slot}")
	public ResponseEntity<InputStreamResource> downloadUnderstandingFile(
			@PathVariable("id") int id,
			@PathVariable("slot") String slot,
			HttpServletRequest request) {
		JwtAuthInterceptor.requireUser(request);
		return fileResponse(documentService.downloadUnderstandingFile(id, slot));
	}

	@GetMapping("/kickoffs")
	public ResponseEntity<List<Map<String, Object>>> listKickoffs(
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(documentService.listKickoffs(status, user));
	}

	@GetMapping("/people-options")
	public ResponseEntity<Map<String, Object>> documentPeopleOptions(
			@RequestParam(value = "projectId", required = false) Integer projectId,
			@RequestParam(value = "purpose", required = false) String purpose,
			@RequestParam(value = "recordId", required = false) Integer recordId,
			@RequestParam(value = "q", required = false) String q,
			@RequestParam(value = "after", required = false) String after,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(documentService.getDocumentPeopleOptions(user, projectId, purpose, recordId, q, after));
	}

	@GetMapping("/kickoffs/people-options")
	public ResponseEntity<Map<String, Object>> kickoffPeopleOptions(
			@RequestParam(value = "q", required = false) String q,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(documentService.getKickoffPeopleOptions(user, q));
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

	@GetMapping("/kickoffs/{id}")
	public ResponseEntity<Map<String, Object>> getKickoff(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okData(documentService.getKickoff(id, user));
	}

	@PatchMapping("/kickoffs/{id}/status")
	public ResponseEntity<Map<String, Object>> updateKickoffStatus(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okData(documentService.updateKickoffStatus(id, body, user));
	}

	private static ResponseEntity<InputStreamResource> fileResponse(
			MobileDocumentService.MobileFileResource fileResource) {
		String safeName = fileResource.getFilename().replace("\"", "_");
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeName + "\"")
				.cacheControl(CacheControl.noStore())
				.contentLength(fileResource.getContentLength())
				.contentType(MediaType.APPLICATION_OCTET_STREAM)
				.body(fileResource.getResource());
	}

	private static <T> ResponseEntity<T> noStore(T body) {
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(body);
	}
}
