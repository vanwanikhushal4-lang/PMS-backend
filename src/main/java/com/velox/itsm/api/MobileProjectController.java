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
 * JWT-protected Projects REST endpoints backed by scm7 ProjectData and DaywiseTask data.
 */
@RestController
@RequestMapping("/api/mobile/projects")
public class MobileProjectController {

	private final MobilePmsService pmsService;

	public MobileProjectController(MobilePmsService pmsService) {
		this.pmsService = pmsService;
	}

	@GetMapping
	public ResponseEntity<List<Map<String, Object>>> list(
			@RequestParam(value = "q", required = false) String query,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(pmsService.getProjects(user, query));
	}

	@GetMapping("/tasks")
	public ResponseEntity<List<Map<String, Object>>> projectTasks(
			@RequestParam("customer") String customer,
			@RequestParam("productSuit") String productSuit,
			@RequestParam("productTool") String productTool,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(pmsService.getProjectTasks(customer, productSuit, productTool, user));
	}

	@PostMapping
	public ResponseEntity<Map<String, Object>> create(
			@RequestBody MobileCreateProjectRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.status(HttpStatus.CREATED)
				.cacheControl(CacheControl.noStore())
				.body(pmsService.createProject(body, user));
	}
}
