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
 * JWT-protected Purchase Orders, Collection reviews, PO file attachments, and Sales Handover Forms (FormA, Form2, FORM3).
 */
@RestController
@RequestMapping("/api/mobile/sales")
public class MobilePurchaseOrderController {

	private final MobilePurchaseOrderService poService;

	public MobilePurchaseOrderController(MobilePurchaseOrderService poService) {
		this.poService = poService;
	}

	// -----------------------------------------------------------------------
	// Purchase Orders
	// -----------------------------------------------------------------------

	@GetMapping("/purchase-orders")
	public ResponseEntity<Map<String, Object>> listPurchaseOrders(
			@RequestParam(value = "scope", required = false) String scope,
			@RequestParam(value = "customerName", required = false) String customerName,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(poService.listPurchaseOrders(scope, customerName, user));
	}

	@GetMapping("/purchase-orders/{id}")
	public ResponseEntity<Map<String, Object>> getPurchaseOrder(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(poService.getPurchaseOrder(id, user));
	}

	@PostMapping("/purchase-orders")
	public ResponseEntity<Map<String, Object>> createPurchaseOrder(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Purchase Order raised", poService.createPurchaseOrder(body, user));
	}

	@PostMapping("/purchase-orders/{id}/sm-review")
	public ResponseEntity<Map<String, Object>> smReviewPurchaseOrder(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(poService.smReviewPurchaseOrder(id, body, user));
	}

	@PostMapping("/purchase-orders/{id}/collection-review")
	public ResponseEntity<Map<String, Object>> collectionReviewPurchaseOrder(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(poService.collectionReviewPurchaseOrder(id, body, user));
	}

	@PatchMapping("/purchase-orders/{id}/form-status")
	public ResponseEntity<Map<String, Object>> updateFormStatus(
			@PathVariable("id") int id,
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(poService.updatePurchaseOrderFormStatus(id, body, user));
	}

	@PostMapping("/purchase-orders/{id}/files")
	public ResponseEntity<Map<String, Object>> uploadFile(
			@PathVariable("id") int id,
			@RequestParam(value = "slot", defaultValue = "po") String slot,
			@RequestParam("file") MultipartFile file,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okData(poService.uploadPurchaseOrderFile(id, slot, file, user));
	}

	@GetMapping("/purchase-orders/{id}/files/{slot}")
	public ResponseEntity<InputStreamResource> downloadFile(
			@PathVariable("id") int id,
			@PathVariable("slot") String slot,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		MobileDocumentService.MobileFileResource resource = poService.downloadPurchaseOrderFile(id, slot, user);
		String safeName = resource.getFilename().replace("\"", "_");
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeName + "\"")
				.cacheControl(CacheControl.noStore())
				.contentLength(resource.getContentLength())
				.contentType(MediaType.APPLICATION_OCTET_STREAM)
				.body(resource.getResource());
	}

	// -----------------------------------------------------------------------
	// Onboarding Forms (FormA, Form2, FORM3)
	// -----------------------------------------------------------------------

	@GetMapping("/forms/form-a")
	public ResponseEntity<Map<String, Object>> listFormA(
			@RequestParam(value = "poNumber", required = false) String poNumber,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(poService.listFormA(poNumber, user));
	}

	@PostMapping("/forms/form-a")
	public ResponseEntity<Map<String, Object>> createFormA(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Form A submitted", poService.createFormA(body, user));
	}

	@GetMapping("/forms/form-2")
	public ResponseEntity<Map<String, Object>> listForm2(
			@RequestParam(value = "poNumber", required = false) String poNumber,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(poService.listForm2(poNumber, user));
	}

	@PostMapping("/forms/form-2")
	public ResponseEntity<Map<String, Object>> createForm2(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Form 2 submitted", poService.createForm2(body, user));
	}

	@GetMapping("/forms/form-3")
	public ResponseEntity<Map<String, Object>> listForm3(
			@RequestParam(value = "poNumber", required = false) String poNumber,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return okItems(poService.listForm3(poNumber, user));
	}

	@PostMapping("/forms/form-3")
	public ResponseEntity<Map<String, Object>> createForm3(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = requireAuthenticated(request);
		return createdData("Form 3 submitted", poService.createForm3(body, user));
	}
}
