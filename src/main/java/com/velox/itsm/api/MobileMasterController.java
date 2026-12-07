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
 * JWT-protected master dropdown endpoints for mobile PMS and Helpdesk forms.
 */
@RestController
@RequestMapping("/api/mobile/masters")
public class MobileMasterController {

	private final MobileMasterService masterService;

	public MobileMasterController(MobileMasterService masterService) {
		this.masterService = masterService;
	}

	@GetMapping("/pms-options")
	public ResponseEntity<Map<String, Object>> pmsOptions(
			@RequestParam(value = "productSuit", required = false) String productSuit,
			HttpServletRequest request) {
		JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(masterService.getPmsOptions(productSuit));
	}

	@GetMapping("/helpdesk-options")
	public ResponseEntity<Map<String, Object>> helpdeskOptions(
			@RequestParam(value = "category", required = false) String category,
			@RequestParam(value = "subCategory1", required = false) String subCategory1,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(masterService.getHelpdeskOptions(user, category, subCategory1));
	}
}
