package com.velox.itsm.api;

import java.util.List;
import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * JWT-protected REST endpoints for user creation and company user directory listing.
 */
@RestController
@RequestMapping("/api/mobile/users")
public class MobileUserController {

	private final MobileUserService userService;

	public MobileUserController(MobileUserService userService) {
		this.userService = userService;
	}

	@PostMapping
	public ResponseEntity<Map<String, Object>> createUser(
			@RequestBody MobileCreateUserRequest body,
			HttpServletRequest request) {
		MobileUserClaims actor = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.status(HttpStatus.CREATED)
				.cacheControl(CacheControl.noStore())
				.body(userService.createUser(body, actor));
	}

	@GetMapping
	public ResponseEntity<List<Map<String, Object>>> listUsers(
			@RequestParam(value = "q", required = false) String q,
			@RequestParam(value = "role", required = false) String role,
			HttpServletRequest request) {
		MobileUserClaims actor = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(userService.listUsers(actor, q, role));
	}

	@GetMapping("/me/direct-reports")
	public ResponseEntity<Map<String, Object>> directReports(
			@RequestParam(value = "q", required = false) String q,
			@RequestParam(value = "cursor", required = false) String cursor,
			@RequestParam(value = "limit", defaultValue = "50") int limit,
			HttpServletRequest request) {
		MobileUserClaims actor = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(userService.getDirectReports(actor, q, cursor, limit));
	}

	@GetMapping("/me/team")
	public ResponseEntity<Map<String, Object>> myTeam(
			@RequestParam(value = "q", required = false) String q,
			@RequestParam(value = "after", required = false) String after,
			HttpServletRequest request) {
		MobileUserClaims actor = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(userService.getMyTeam(actor, after, q));
	}
}
