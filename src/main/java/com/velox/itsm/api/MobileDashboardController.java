package com.velox.itsm.api;

import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * JWT-protected Home Dashboard and Notifications REST endpoints.
 */
@RestController
@RequestMapping("/api/mobile")
public class MobileDashboardController {

	private final MobileDashboardService dashboardService;

	public MobileDashboardController(MobileDashboardService dashboardService) {
		this.dashboardService = dashboardService;
	}

	@GetMapping("/dashboard")
	public ResponseEntity<Map<String, Object>> dashboard(HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(dashboardService.getDashboardSummary(user));
	}

	@GetMapping("/notifications")
	public ResponseEntity<Map<String, Object>> notifications(
			@RequestParam(value = "limit", required = false) Integer limit,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(dashboardService.getNotifications(user, limit));
	}
}
