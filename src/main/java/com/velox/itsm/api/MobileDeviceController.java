package com.velox.itsm.api;

import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated mobile device registration used by push notification providers. */
@RestController
@RequestMapping("/api/mobile/devices")
public class MobileDeviceController {

	private final MobileOverdueNotificationService notificationService;

	public MobileDeviceController(MobileOverdueNotificationService notificationService) {
		this.notificationService = notificationService;
	}

	@PostMapping
	public ResponseEntity<Map<String, Object>> register(
			@RequestBody MobileDeviceTokenRequest body, HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okData(notificationService.registerDevice(user, body));
	}

	@DeleteMapping
	public ResponseEntity<Map<String, Object>> unregister(
			@RequestBody MobileDeviceTokenRequest body, HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(notificationService.unregisterDevice(user, body));
	}
}
