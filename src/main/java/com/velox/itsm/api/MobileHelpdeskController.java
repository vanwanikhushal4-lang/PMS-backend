package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.createdData;
import static com.velox.itsm.api.MobileApiResponses.okData;
import static com.velox.itsm.api.MobileApiResponses.okItems;

import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * JWT-protected Helpdesk dashboard, SLA reports, outage announcements, and feedback endpoints.
 */
@RestController
@RequestMapping("/api/mobile/helpdesk")
public class MobileHelpdeskController {

	private final MobileHelpdeskService helpdeskService;

	public MobileHelpdeskController(MobileHelpdeskService helpdeskService) {
		this.helpdeskService = helpdeskService;
	}

	@GetMapping("/dashboard")
	public ResponseEntity<Map<String, Object>> dashboard(HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okData(helpdeskService.getHelpdeskDashboard(user));
	}

	@GetMapping("/sla-report")
	public ResponseEntity<Map<String, Object>> slaReport(
			@RequestParam(value = "type", required = false) String type,
			@RequestParam(value = "status", required = false) String status,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okData(helpdeskService.getSlaReport(type, status, user));
	}

	@GetMapping("/outages")
	public ResponseEntity<Map<String, Object>> outages(HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okItems(helpdeskService.listOutagesForUser(user));
	}

	@GetMapping("/feedback")
	public ResponseEntity<Map<String, Object>> listFeedback(HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return okItems(helpdeskService.listFeedback(user));
	}

	@PostMapping("/feedback")
	public ResponseEntity<Map<String, Object>> submitFeedback(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return createdData("Feedback submitted", helpdeskService.submitFeedback(body, user));
	}
}
