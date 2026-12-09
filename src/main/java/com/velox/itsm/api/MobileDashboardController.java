package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.okData;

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

	@GetMapping("/dashboard/admin")
	public ResponseEntity<Map<String, Object>> adminDashboard(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okData(dashboardService.getAdminDashboardSummary());
	}

	@GetMapping("/dashboard/hr")
	public ResponseEntity<Map<String, Object>> hrDashboard(
			@RequestParam(value = "company", required = false) String company,
			HttpServletRequest request) {
		MobileRoleGuard.requireAnyRole(request, "Admin", "HR");
		return okData(dashboardService.getHrDashboardSummary(company));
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
