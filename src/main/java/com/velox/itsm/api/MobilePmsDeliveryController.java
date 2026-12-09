package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.createdData;
import static com.velox.itsm.api.MobileApiResponses.okData;
import static com.velox.itsm.api.MobileApiResponses.okItems;
import static com.velox.itsm.api.MobileApiResponses.okMessage;
import static com.velox.itsm.api.MobileRoleGuard.requireAuthenticated;

import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * JWT-protected Customization, Compliance upload, and RFP task lifecycle endpoints under /api/mobile/pms.
 */
@RestController
@RequestMapping("/api/mobile/pms")
public class MobilePmsDeliveryController {

	private final MobilePmsDeliveryService deliveryService;

	public MobilePmsDeliveryController(MobilePmsDeliveryService deliveryService) {
		this.deliveryService = deliveryService;
	}

	// -----------------------------------------------------------------------
	// Customization Tasks
	// -----------------------------------------------------------------------

	@GetMapping("/customization-tasks")
	public ResponseEntity<Map<String, Object>> listCustomizationTasks(
			@RequestParam(value = "scope", required = false) String scope,
			@RequestParam(value = "status", required = false) String status,
			@RequestParam(value = "customer", required = false) String customer,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(deliveryService.listCustomizationTasks(scope, status, customer, user));
	}

	@GetMapping("/customization-tasks/{id}")
	public ResponseEntity<Map<String, Object>> getCustomizationTask(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(deliveryService.getCustomizationTask(id, user));
	}

	@PostMapping("/customization-tasks")
	public ResponseEntity<Map<String, Object>> createCustomizationTask(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Customization task created", deliveryService.createCustomizationTask(body, user));
	}

	@PostMapping("/customization-tasks/{id}/assign")
	public ResponseEntity<Map<String, Object>> assignCustomizationTask(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(deliveryService.assignCustomizationTask(id, body, user));
	}

	@PostMapping("/customization-tasks/{id}/status")
	public ResponseEntity<Map<String, Object>> updateCustomizationStatus(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(deliveryService.updateCustomizationStatus(id, body, user));
	}

	@PostMapping("/customization-tasks/{id}/test")
	public ResponseEntity<Map<String, Object>> testCustomizationTask(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(deliveryService.testCustomizationTask(id, body, user));
	}

	@PostMapping("/customization-tasks/{id}/deliver")
	public ResponseEntity<Map<String, Object>> deliverCustomizationTask(
			@PathVariable("id") int id,
			@RequestBody(required = false) Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(deliveryService.deliverCustomizationTask(id, body, user));
	}

	// -----------------------------------------------------------------------
	// Compliance Uploads
	// -----------------------------------------------------------------------

	@GetMapping("/compliance")
	public ResponseEntity<Map<String, Object>> listComplianceUploads(
			@RequestParam(value = "customer", required = false) String customer,
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		requireAuthenticated(request);
		return okItems(deliveryService.listComplianceUploads(customer, status));
	}

	@PostMapping("/compliance")
	public ResponseEntity<Map<String, Object>> createComplianceUpload(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Compliance entry created", deliveryService.createComplianceUpload(body, user));
	}

	@PostMapping("/compliance/{id}/file")
	public ResponseEntity<Map<String, Object>> uploadComplianceFile(
			@PathVariable("id") int id,
			@RequestParam("file") MultipartFile file,
			HttpServletRequest request) {
		requireAuthenticated(request);
		return okData(deliveryService.uploadComplianceFile(id, file));
	}

	@GetMapping("/compliance/{id}/file")
	public ResponseEntity<InputStreamResource> downloadComplianceFile(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		requireAuthenticated(request);
		MobileDocumentService.MobileFileResource resource = deliveryService.downloadComplianceFile(id);
		String safeName = resource.getFilename().replace("\"", "_");
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeName + "\"")
				.cacheControl(CacheControl.noStore())
				.contentLength(resource.getContentLength())
				.contentType(MediaType.APPLICATION_OCTET_STREAM)
				.body(resource.getResource());
	}

	@DeleteMapping("/compliance/{id}")
	public ResponseEntity<Map<String, Object>> deleteComplianceUpload(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okMessage("Compliance entry deleted", deliveryService.deleteComplianceUpload(id, user));
	}

	// -----------------------------------------------------------------------
	// RFP Tasks
	// -----------------------------------------------------------------------

	@GetMapping("/rfp-tasks")
	public ResponseEntity<Map<String, Object>> listRfpTasks(
			@RequestParam(value = "scope", required = false) String scope,
			@RequestParam(value = "status", required = false) String status,
			@RequestParam(value = "customer", required = false) String customer,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(deliveryService.listRfpTasks(scope, status, customer, user));
	}

	@GetMapping("/rfp-tasks/{id}")
	public ResponseEntity<Map<String, Object>> getRfpTask(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(deliveryService.getRfpTask(id, user));
	}

	@PostMapping("/rfp-tasks")
	public ResponseEntity<Map<String, Object>> createRfpTask(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("RFP task created", deliveryService.createRfpTask(body, user));
	}

	@PostMapping("/rfp-tasks/{id}/assign")
	public ResponseEntity<Map<String, Object>> assignRfpTask(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(deliveryService.assignRfpTask(id, body, user));
	}

	@PostMapping("/rfp-tasks/{id}/status")
	public ResponseEntity<Map<String, Object>> updateRfpStatus(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(deliveryService.updateRfpStatus(id, body, user));
	}

	@PostMapping("/rfp-tasks/{id}/test")
	public ResponseEntity<Map<String, Object>> testRfpTask(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(deliveryService.testRfpTask(id, body, user));
	}

	@PostMapping("/rfp-tasks/{id}/deliver")
	public ResponseEntity<Map<String, Object>> deliverRfpTask(
			@PathVariable("id") int id,
			@RequestBody(required = false) Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(deliveryService.deliverRfpTask(id, body, user));
	}

	@PostMapping("/rfp-tasks/{id}/revise-date")
	public ResponseEntity<Map<String, Object>> reviseRfpDate(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(deliveryService.reviseRfpDate(id, body, user));
	}

	@PostMapping("/rfp-tasks/{id}/approve-date")
	public ResponseEntity<Map<String, Object>> approveRfpDate(
			@PathVariable("id") int id,
			@RequestBody(required = false) Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(deliveryService.approveRfpDate(id, body, user));
	}

	@PostMapping("/rfp-tasks/{id}/delay-reason")
	public ResponseEntity<Map<String, Object>> saveRfpDelayReason(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(deliveryService.saveRfpDelayReason(id, body, user));
	}
}
