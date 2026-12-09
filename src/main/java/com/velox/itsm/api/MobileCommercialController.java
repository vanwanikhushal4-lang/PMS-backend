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
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * JWT-protected Commercial License and Partner/Vendor Registration endpoints under /api/mobile/sales.
 */
@RestController
@RequestMapping("/api/mobile/sales")
public class MobileCommercialController {

	private final MobileCommercialService commercialService;

	public MobileCommercialController(MobileCommercialService commercialService) {
		this.commercialService = commercialService;
	}

	// -----------------------------------------------------------------------
	// Licenses
	// -----------------------------------------------------------------------

	@GetMapping("/licenses")
	public ResponseEntity<Map<String, Object>> listLicenses(
			@RequestParam(value = "scope", required = false) String scope,
			@RequestParam(value = "clientName", required = false) String clientName,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(commercialService.listLicenses(scope, clientName, user));
	}

	@GetMapping("/licenses/{id}")
	public ResponseEntity<Map<String, Object>> getLicense(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(commercialService.getLicense(id, user));
	}

	@PostMapping("/licenses")
	public ResponseEntity<Map<String, Object>> createLicense(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("License request submitted", commercialService.createLicense(body, user));
	}

	@PostMapping("/licenses/{id}/sm-review")
	public ResponseEntity<Map<String, Object>> smReviewLicense(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(commercialService.smReviewLicense(id, body, user));
	}

	@PostMapping("/licenses/{id}/bh-review")
	public ResponseEntity<Map<String, Object>> bhReviewLicense(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(commercialService.bhReviewLicense(id, body, user));
	}

	@PatchMapping("/licenses/{id}/payment")
	public ResponseEntity<Map<String, Object>> updateLicensePayment(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(commercialService.updateLicensePayment(id, body, user));
	}

	// -----------------------------------------------------------------------
	// Registrations
	// -----------------------------------------------------------------------

	@GetMapping("/registrations")
	public ResponseEntity<Map<String, Object>> listRegistrations(
			@RequestParam(value = "status", required = false) String status,
			@RequestParam(value = "category", required = false) String category,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(commercialService.listRegistrations(status, category, user));
	}

	@GetMapping("/registrations/{id}")
	public ResponseEntity<Map<String, Object>> getRegistration(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(commercialService.getRegistration(id, user));
	}

	@PostMapping("/registrations")
	public ResponseEntity<Map<String, Object>> createRegistration(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Registration submitted", commercialService.createRegistration(body, user));
	}

	@PostMapping("/registrations/{id}/review")
	public ResponseEntity<Map<String, Object>> reviewRegistration(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(commercialService.reviewRegistration(id, body, user));
	}

	@PostMapping("/registrations/{id}/files")
	public ResponseEntity<Map<String, Object>> uploadRegistrationFile(
			@PathVariable("id") int id,
			@RequestParam(value = "slot", defaultValue = "pan") String slot,
			@RequestParam("file") MultipartFile file,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(commercialService.uploadRegistrationFile(id, slot, file, user));
	}

	@GetMapping("/registrations/{id}/files/{slot}")
	public ResponseEntity<InputStreamResource> downloadRegistrationFile(
			@PathVariable("id") int id,
			@PathVariable("slot") String slot,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		MobileDocumentService.MobileFileResource resource = commercialService.downloadRegistrationFile(id, slot, user);
		String safeName = resource.getFilename().replace("\"", "_");
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeName + "\"")
				.cacheControl(CacheControl.noStore())
				.contentLength(resource.getContentLength())
				.contentType(MediaType.APPLICATION_OCTET_STREAM)
				.body(resource.getResource());
	}
}
