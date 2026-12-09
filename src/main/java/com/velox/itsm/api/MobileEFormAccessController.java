package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.createdData;
import static com.velox.itsm.api.MobileApiResponses.okData;
import static com.velox.itsm.api.MobileApiResponses.okItems;
import static com.velox.itsm.api.MobileApiResponses.okMessage;
import static com.velox.itsm.api.MobileRoleGuard.requireAuthenticated;

import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * JWT-protected E-Form Dashboard, AD User Provisioning, Business ID Requests, and SMTP Requests endpoints.
 */
@RestController
@RequestMapping("/api/mobile/eforms")
public class MobileEFormAccessController {

	private final MobileEFormAccessService accessService;

	public MobileEFormAccessController(MobileEFormAccessService accessService) {
		this.accessService = accessService;
	}

	@GetMapping("/dashboard")
	public ResponseEntity<Map<String, Object>> dashboard(HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(accessService.getDashboard(user));
	}

	// -----------------------------------------------------------------------
	// AD User Onboarding
	// -----------------------------------------------------------------------

	@GetMapping("/ad-users")
	public ResponseEntity<Map<String, Object>> listAdUsers(
			@RequestParam(value = "company", required = false) String company,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(accessService.listAdUsers(company, user));
	}

	@GetMapping("/ad-users/{id}")
	public ResponseEntity<Map<String, Object>> getAdUser(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(accessService.getAdUser(id, user));
	}

	@PostMapping("/ad-users")
	public ResponseEntity<Map<String, Object>> createAdUser(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("AD user record created", accessService.createAdUser(body, user));
	}

	@DeleteMapping("/ad-users/{id}")
	public ResponseEntity<Map<String, Object>> deleteAdUser(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okMessage("AD user record deleted", accessService.deleteAdUser(id, user));
	}

	// -----------------------------------------------------------------------
	// Business ID Requests
	// -----------------------------------------------------------------------

	@GetMapping("/business-ids")
	public ResponseEntity<Map<String, Object>> listBusinessIdRequests(
			@RequestParam(value = "scope", required = false) String scope,
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(accessService.listBusinessIdRequests(scope, status, user));
	}

	@GetMapping("/business-ids/{id}")
	public ResponseEntity<Map<String, Object>> getBusinessIdRequest(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(accessService.getBusinessIdRequest(id, user));
	}

	@PostMapping("/business-ids")
	public ResponseEntity<Map<String, Object>> createBusinessIdRequest(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Business ID request raised", accessService.createBusinessIdRequest(body, user));
	}

	@PostMapping("/business-ids/{id}/manager-review")
	public ResponseEntity<Map<String, Object>> managerReviewBusinessId(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(accessService.managerReviewBusinessId(id, body, user));
	}

	@PostMapping("/business-ids/{id}/gal-review")
	public ResponseEntity<Map<String, Object>> galReviewBusinessId(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(accessService.galReviewBusinessId(id, body, user));
	}

	@PostMapping("/business-ids/{id}/mail-admin-review")
	public ResponseEntity<Map<String, Object>> mailAdminReviewBusinessId(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(accessService.mailAdminReviewBusinessId(id, body, user));
	}

	@PostMapping("/business-ids/{id}/close")
	public ResponseEntity<Map<String, Object>> closeBusinessIdRequest(
			@PathVariable("id") int id,
			@RequestBody(required = false) Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(accessService.closeBusinessIdRequest(id, body, user));
	}

	@PostMapping("/business-ids/{id}/reopen")
	public ResponseEntity<Map<String, Object>> reopenBusinessIdRequest(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(accessService.reopenBusinessIdRequest(id, body, user));
	}

	// -----------------------------------------------------------------------
	// SMTP Requests
	// -----------------------------------------------------------------------

	@GetMapping("/smtp")
	public ResponseEntity<Map<String, Object>> listSmtpRequests(
			@RequestParam(value = "scope", required = false) String scope,
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(accessService.listSmtpRequests(scope, status, user));
	}

	@GetMapping("/smtp/{id}")
	public ResponseEntity<Map<String, Object>> getSmtpRequest(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(accessService.getSmtpRequest(id, user));
	}

	@PostMapping("/smtp")
	public ResponseEntity<Map<String, Object>> createSmtpRequest(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("SMTP request raised", accessService.createSmtpRequest(body, user));
	}

	@PostMapping("/smtp/{id}/manager-review")
	public ResponseEntity<Map<String, Object>> managerReviewSmtp(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(accessService.managerReviewSmtp(id, body, user));
	}

	@PostMapping("/smtp/{id}/mail-admin-review")
	public ResponseEntity<Map<String, Object>> mailAdminReviewSmtp(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(accessService.mailAdminReviewSmtp(id, body, user));
	}

	@PostMapping("/smtp/{id}/close")
	public ResponseEntity<Map<String, Object>> closeSmtpRequest(
			@PathVariable("id") int id,
			@RequestBody(required = false) Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(accessService.closeSmtpRequest(id, body, user));
	}

	@PostMapping("/smtp/{id}/reopen")
	public ResponseEntity<Map<String, Object>> reopenSmtpRequest(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(accessService.reopenSmtpRequest(id, body, user));
	}
}
