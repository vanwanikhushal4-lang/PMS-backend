package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.createdData;
import static com.velox.itsm.api.MobileApiResponses.okData;
import static com.velox.itsm.api.MobileApiResponses.okItems;
import static com.velox.itsm.api.MobileRoleGuard.requireAuthenticated;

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
 * JWT-protected E-Form Software Request, Release, Transfer, and Software Inventory endpoints.
 */
@RestController
@RequestMapping("/api/mobile/eforms")
public class MobileEFormSoftwareController {

	private final MobileEFormSoftwareService softwareService;

	public MobileEFormSoftwareController(MobileEFormSoftwareService softwareService) {
		this.softwareService = softwareService;
	}

	// -----------------------------------------------------------------------
	// User Software Inventory
	// -----------------------------------------------------------------------

	@GetMapping("/my-software")
	public ResponseEntity<Map<String, Object>> listMySoftware(
			@RequestParam(value = "username", required = false) String username,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(softwareService.listMySoftware(username, user));
	}

	@PostMapping("/my-software")
	public ResponseEntity<Map<String, Object>> createUserSoftwareMapping(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Software inventory mapping created",
				softwareService.createUserSoftwareMapping(body, user));
	}

	// -----------------------------------------------------------------------
	// Software Requests
	// -----------------------------------------------------------------------

	@GetMapping("/software-requests")
	public ResponseEntity<Map<String, Object>> listSoftwareRequests(
			@RequestParam(value = "scope", required = false) String scope,
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(softwareService.listSoftwareRequests(scope, status, user));
	}

	@GetMapping("/software-requests/{id}")
	public ResponseEntity<Map<String, Object>> getSoftwareRequest(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.getSoftwareRequest(id, user));
	}

	@PostMapping("/software-requests")
	public ResponseEntity<Map<String, Object>> createSoftwareRequest(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Software request raised", softwareService.createSoftwareRequest(body, user));
	}

	@PostMapping("/software-requests/{id}/compliance-review")
	public ResponseEntity<Map<String, Object>> complianceReviewSoftwareRequest(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.complianceReviewSoftwareRequest(id, body, user));
	}

	@PostMapping("/software-requests/{id}/manager-review")
	public ResponseEntity<Map<String, Object>> managerReviewSoftwareRequest(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.managerReviewSoftwareRequest(id, body, user));
	}

	@PostMapping("/software-requests/{id}/support-resolve")
	public ResponseEntity<Map<String, Object>> supportResolveSoftwareRequest(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.supportResolveSoftwareRequest(id, body, user));
	}

	@PostMapping("/software-requests/{id}/close")
	public ResponseEntity<Map<String, Object>> closeSoftwareRequest(
			@PathVariable("id") int id,
			@RequestBody(required = false) Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.closeSoftwareRequest(id, body, user));
	}

	@PostMapping("/software-requests/{id}/reopen")
	public ResponseEntity<Map<String, Object>> reopenSoftwareRequest(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.reopenSoftwareRequest(id, body, user));
	}

	// -----------------------------------------------------------------------
	// Software Releases
	// -----------------------------------------------------------------------

	@GetMapping("/software-releases")
	public ResponseEntity<Map<String, Object>> listSoftwareReleases(
			@RequestParam(value = "scope", required = false) String scope,
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(softwareService.listSoftwareReleases(scope, status, user));
	}

	@GetMapping("/software-releases/{id}")
	public ResponseEntity<Map<String, Object>> getSoftwareRelease(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.getSoftwareRelease(id, user));
	}

	@PostMapping("/software-releases")
	public ResponseEntity<Map<String, Object>> createSoftwareRelease(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Software release raised", softwareService.createSoftwareRelease(body, user));
	}

	@PostMapping("/software-releases/{id}/review")
	public ResponseEntity<Map<String, Object>> reviewSoftwareRelease(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.reviewSoftwareRelease(id, body, user));
	}

	@PostMapping("/software-releases/{id}/resolve")
	public ResponseEntity<Map<String, Object>> resolveSoftwareRelease(
			@PathVariable("id") int id,
			@RequestBody(required = false) Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.resolveSoftwareRelease(id, body, user));
	}

	@PostMapping("/software-releases/{id}/close")
	public ResponseEntity<Map<String, Object>> closeSoftwareRelease(
			@PathVariable("id") int id,
			@RequestBody(required = false) Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.closeSoftwareRelease(id, body, user));
	}

	@PostMapping("/software-releases/{id}/reopen")
	public ResponseEntity<Map<String, Object>> reopenSoftwareRelease(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.reopenSoftwareRelease(id, body, user));
	}

	// -----------------------------------------------------------------------
	// Software Transfers
	// -----------------------------------------------------------------------

	@GetMapping("/software-transfers")
	public ResponseEntity<Map<String, Object>> listSoftwareTransfers(
			@RequestParam(value = "scope", required = false) String scope,
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(softwareService.listSoftwareTransfers(scope, status, user));
	}

	@GetMapping("/software-transfers/{id}")
	public ResponseEntity<Map<String, Object>> getSoftwareTransfer(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.getSoftwareTransfer(id, user));
	}

	@PostMapping("/software-transfers")
	public ResponseEntity<Map<String, Object>> createSoftwareTransfer(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Software transfer raised", softwareService.createSoftwareTransfer(body, user));
	}

	@PostMapping("/software-transfers/{id}/review")
	public ResponseEntity<Map<String, Object>> reviewSoftwareTransfer(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.reviewSoftwareTransfer(id, body, user));
	}

	@PostMapping("/software-transfers/{id}/close")
	public ResponseEntity<Map<String, Object>> closeSoftwareTransfer(
			@PathVariable("id") int id,
			@RequestBody(required = false) Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.closeSoftwareTransfer(id, body, user));
	}

	@PostMapping("/software-transfers/{id}/reopen")
	public ResponseEntity<Map<String, Object>> reopenSoftwareTransfer(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(softwareService.reopenSoftwareTransfer(id, body, user));
	}
}
