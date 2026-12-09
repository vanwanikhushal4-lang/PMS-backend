package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.createdData;
import static com.velox.itsm.api.MobileApiResponses.okData;
import static com.velox.itsm.api.MobileApiResponses.okItems;
import static com.velox.itsm.api.MobileApiResponses.okMessage;

import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * JWT-protected Admin endpoints for user accounts, AD sync, bulk user upload, and MFA policy.
 */
@RestController
@RequestMapping("/api/mobile/admin")
public class MobileAdminUserController {

	private final MobileAdminUserService userService;

	public MobileAdminUserController(MobileAdminUserService userService) {
		this.userService = userService;
	}

	@GetMapping("/users")
	public ResponseEntity<Map<String, Object>> listUsers(
			@RequestParam(value = "company", required = false) String company,
			@RequestParam(value = "role", required = false) String role,
			@RequestParam(value = "query", required = false) String query,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(userService.listUsers(company, role, query));
	}

	@GetMapping("/users/options")
	public ResponseEntity<Map<String, Object>> userOptions(
			@RequestParam(value = "company", required = false) String company,
			@RequestParam(value = "branch", required = false) String branch,
			@RequestParam(value = "department", required = false) String department,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okData(userService.getUserFormOptions(company, branch, department));
	}

	@GetMapping("/users/ad")
	public ResponseEntity<Map<String, Object>> listAdUsers(
			@RequestParam(value = "company", required = false) String company,
			@RequestParam(value = "query", required = false) String query,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(userService.listAdUsers(company, query));
	}

	@PostMapping("/users/ad/sync")
	public ResponseEntity<Map<String, Object>> syncAdUsers(
			@RequestBody(required = false) Map<String, String> body,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		String company = body == null ? null : body.get("company");
		return okMessage("AD sync completed", userService.syncAdUsers(company));
	}

	@PostMapping("/users/bulk-upload")
	public ResponseEntity<Map<String, Object>> bulkUploadUsers(
			@RequestParam("file") MultipartFile file,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Bulk user upload processed", userService.bulkUploadUsers(file));
	}

	@GetMapping("/users/{id}")
	public ResponseEntity<Map<String, Object>> getUser(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okData(userService.getUser(id));
	}

	@PostMapping("/users")
	public ResponseEntity<Map<String, Object>> createUser(
			@RequestBody MobileAdminUserRequest body,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("User created", userService.createUser(body));
	}

	@PutMapping("/users/{id}")
	public ResponseEntity<Map<String, Object>> updateUser(
			@PathVariable("id") int id,
			@RequestBody MobileAdminUserRequest body,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("User updated", userService.updateUser(id, body));
	}

	@PatchMapping("/users/{id}/password")
	public ResponseEntity<Map<String, Object>> resetPassword(
			@PathVariable("id") int id,
			@RequestBody Map<String, String> body,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		String password = body == null ? null : body.get("password");
		String confirmPassword = body == null ? null : body.get("confirmPassword");
		return okMessage("Password updated", userService.resetPassword(id, password, confirmPassword));
	}

	@DeleteMapping("/users/{id}")
	public ResponseEntity<Map<String, Object>> deleteUser(
			@PathVariable("id") int id,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("User deleted", userService.deleteUser(id));
	}

	@GetMapping("/mfa-policy")
	public ResponseEntity<Map<String, Object>> getMfaPolicy(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okData(userService.getMfaPolicy());
	}

	@PutMapping("/mfa-policy")
	public ResponseEntity<Map<String, Object>> updateMfaPolicy(
			@RequestBody Map<String, String> body,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		String authType = body == null ? null : body.get("authenticationType");
		return okMessage("MFA policy updated", userService.updateMfaPolicy(authType));
	}
}
