package com.velox.itsm.api;

import java.util.List;
import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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

	@GetMapping("/{id}/tasks")
	public ResponseEntity<Map<String, Object>> projectTasksById(
			@PathVariable("id") int projectId,
			@RequestParam(value = "cursor", required = false) String cursor,
			@RequestParam(value = "limit", defaultValue = "50") int limit,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(pmsService.getProjectTasksPage(projectId, cursor, limit, user));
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

	@GetMapping("/{id}")
	public ResponseEntity<Map<String, Object>> detail(
			@PathVariable("id") int projectId,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okData(pmsService.getProjectDetail(projectId, user));
	}

	@DeleteMapping("/{id}")
	public ResponseEntity<Map<String, Object>> delete(
			@PathVariable("id") int projectId,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okMessage("Project deleted", pmsService.deleteProject(projectId, user));
	}

	@GetMapping("/catalog")
	public ResponseEntity<Map<String, Object>> listCatalog(
			@RequestParam(value = "productSuit", required = false) String productSuit,
			@RequestParam(value = "securitySolution", required = false) String securitySolution,
			HttpServletRequest request) {
		JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okItems(pmsService.listProjectCatalog(productSuit, securitySolution));
	}

	@PostMapping("/catalog")
	public ResponseEntity<Map<String, Object>> createCatalog(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.createdData(
				"Project catalog entry created", pmsService.createProjectCatalog(body, user));
	}

	@GetMapping("/teams")
	public ResponseEntity<Map<String, Object>> listTeams(
			@RequestParam(value = "productSuit", required = false) String productSuit,
			@RequestParam(value = "solution", required = false) String solution,
			HttpServletRequest request) {
		JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.okItems(pmsService.listTeams(productSuit, solution));
	}

	@PostMapping("/teams")
	public ResponseEntity<Map<String, Object>> createTeam(
			@RequestBody Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return MobileApiResponses.createdData("Team mapping saved", pmsService.createTeam(body, user));
	}
}
