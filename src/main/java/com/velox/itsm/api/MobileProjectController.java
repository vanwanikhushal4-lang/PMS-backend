package com.velox.itsm.api;

import java.util.List;
import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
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
	private final MobileLegacyStateReconciliationService legacyReconciliationService;

	public MobileProjectController(MobilePmsService pmsService) {
		this(pmsService, null);
	}

	@Autowired
	public MobileProjectController(MobilePmsService pmsService,
			MobileLegacyStateReconciliationService legacyReconciliationService) {
		this.pmsService = pmsService;
		this.legacyReconciliationService = legacyReconciliationService;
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
			@RequestParam(value = "after", required = false) String after,
			@RequestParam(value = "limit", defaultValue = "50") int limit,
			@RequestParam(value = "q", required = false) String q,
			@RequestParam(value = "assigneeId", required = false) Integer assigneeId,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		String effectiveCursor = cursor != null ? cursor : after;
		Map<String, Object> page = (q == null && assigneeId == null)
				? pmsService.getProjectTasksPage(projectId, effectiveCursor, limit, user)
				: pmsService.getProjectTasksPage(projectId, effectiveCursor, limit, q, assigneeId, user);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(page);
	}

	@GetMapping("/{id}/team")
	public ResponseEntity<Map<String, Object>> projectTeam(
			@PathVariable("id") int projectId,
			@RequestParam(value = "q", required = false) String q,
			@RequestParam(value = "after", required = false) String after,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(pmsService.getProjectTeam(projectId, after, q, user));
	}

	@GetMapping("/staffing-options")
	public ResponseEntity<Map<String, Object>> staffingOptions(
			@RequestParam("role") String role,
			@RequestParam(value = "q", required = false) String q,
			@RequestParam(value = "after", required = false) String after,
			@RequestParam(value = "projectManagerId", required = false) Integer projectManagerId,
			@RequestParam(value = "projectId", required = false) Integer projectId,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(pmsService.getProjectStaffingOptions(role, q, after, projectManagerId, projectId, user));
	}

	@PostMapping
	public ResponseEntity<Map<String, Object>> create(
			@RequestBody MobileCreateProjectRequest body,
			@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.status(HttpStatus.CREATED)
				.cacheControl(CacheControl.noStore())
				.body(pmsService.createProject(body, user, idempotencyKey));
	}

	@PatchMapping("/{id}/staffing")
	public ResponseEntity<Map<String, Object>> updateStaffing(
			@PathVariable("id") int projectId,
			@RequestBody MobileUpdateProjectStaffingRequest body,
			@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(pmsService.updateProjectStaffing(projectId, body, user, idempotencyKey));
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

	@PostMapping("/reconcile-legacy")
	public ResponseEntity<Map<String, Object>> reconcileLegacyState(
			@RequestBody(required = false) Map<String, Object> body,
			HttpServletRequest request) {
		MobileUserClaims admin = MobileRoleGuard.requireAdmin(request);
		if (legacyReconciliationService == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "not_found",
					"Legacy state reconciliation is unavailable");
		}
		boolean dryRun = body == null || !Boolean.FALSE.equals(body.get("dryRun"));
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(legacyReconciliationService.reconcileLegacyState(admin.getCompany(), dryRun));
	}
}
