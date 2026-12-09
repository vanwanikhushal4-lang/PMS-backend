package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.createdData;
import static com.velox.itsm.api.MobileApiResponses.okData;
import static com.velox.itsm.api.MobileApiResponses.okItems;
import static com.velox.itsm.api.MobileRoleGuard.requireAuthenticated;

import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * JWT-protected Sales & Finance proposal, revision, pricing catalog, and dashboard endpoints.
 */
@RestController
@RequestMapping("/api/mobile/sales")
public class MobileSalesProposalController {

	private final MobileSalesProposalService proposalService;

	public MobileSalesProposalController(MobileSalesProposalService proposalService) {
		this.proposalService = proposalService;
	}

	@GetMapping("/dashboard")
	public ResponseEntity<Map<String, Object>> dashboard(HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(proposalService.getSalesDashboard(user));
	}

	@GetMapping("/pricing/catalog")
	public ResponseEntity<Map<String, Object>> pricingCatalog(
			@RequestParam(value = "productSuit", required = false) String productSuit,
			@RequestParam(value = "priceType", required = false) String priceType,
			HttpServletRequest request) {
		requireAuthenticated(request);
		return okData(proposalService.getPricingCatalog(productSuit, priceType));
	}

	@GetMapping("/proposals")
	public ResponseEntity<Map<String, Object>> listProposals(
			@RequestParam(value = "scope", required = false) String scope,
			@RequestParam(value = "proposalType", required = false) String proposalType,
			@RequestParam(value = "clientName", required = false) String clientName,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(proposalService.listProposals(scope, proposalType, clientName, user));
	}

	@GetMapping("/proposals/{id}")
	public ResponseEntity<Map<String, Object>> getProposal(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(proposalService.getProposal(id, user));
	}

	@PostMapping("/proposals")
	public ResponseEntity<Map<String, Object>> createProposal(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Proposal submitted", proposalService.createProposal(body, user));
	}

	@PutMapping("/proposals/{id}")
	public ResponseEntity<Map<String, Object>> updateProposal(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(proposalService.updateProposal(id, body, user));
	}

	@PostMapping("/proposals/{id}/sm-review")
	public ResponseEntity<Map<String, Object>> smReviewProposal(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(proposalService.smReviewProposal(id, body, user));
	}

	@PostMapping("/proposals/{id}/md-review")
	public ResponseEntity<Map<String, Object>> mdReviewProposal(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(proposalService.mdReviewProposal(id, body, user));
	}

	@PostMapping("/proposals/{id}/file")
	public ResponseEntity<Map<String, Object>> uploadProposalFile(
			@PathVariable("id") int id,
			@RequestParam("file") MultipartFile file,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(proposalService.uploadProposalFile(id, file, user));
	}

	@GetMapping("/proposals/{id}/file")
	public ResponseEntity<InputStreamResource> downloadProposalFile(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		MobileDocumentService.MobileFileResource resource = proposalService.downloadProposalFile(id, user);
		String safeName = resource.getFilename().replace("\"", "_");
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeName + "\"")
				.cacheControl(CacheControl.noStore())
				.contentLength(resource.getContentLength())
				.contentType(MediaType.APPLICATION_OCTET_STREAM)
				.body(resource.getResource());
	}

	@GetMapping("/proposals/revisions")
	public ResponseEntity<Map<String, Object>> listRevisions(
			@RequestParam(value = "kind", defaultValue = "standard") String kind,
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(proposalService.listRevisions(kind, status, user));
	}

	@GetMapping("/proposals/revisions/{id}")
	public ResponseEntity<Map<String, Object>> getRevision(
			@PathVariable("id") int id,
			@RequestParam(value = "kind", defaultValue = "standard") String kind,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(proposalService.getRevision(id, kind, user));
	}

	@PostMapping("/proposals/{id}/revise")
	public ResponseEntity<Map<String, Object>> createRevision(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Revised proposal created", proposalService.createRevision(id, body, user));
	}

	@PostMapping("/proposals/revisions/{id}/sm-review")
	public ResponseEntity<Map<String, Object>> smReviewRevision(
			@PathVariable("id") int id,
			@RequestParam(value = "kind", defaultValue = "standard") String kind,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(proposalService.smReviewRevision(id, kind, body, user));
	}

	@PostMapping("/proposals/revisions/{id}/md-review")
	public ResponseEntity<Map<String, Object>> mdReviewRevision(
			@PathVariable("id") int id,
			@RequestParam(value = "kind", defaultValue = "standard") String kind,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(proposalService.mdReviewRevision(id, kind, body, user));
	}
}
