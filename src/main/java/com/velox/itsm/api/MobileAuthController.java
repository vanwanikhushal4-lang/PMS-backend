package com.velox.itsm.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.velox.itsm.dao.LoginDao;
import com.velox.itsm.service.LoginService;

import io.jsonwebtoken.JwtException;

/**
 * JSON authentication endpoints for mobile clients.
 */
@RestController
@RequestMapping("/api/mobile/auth")
public class MobileAuthController {

	private final LoginService loginService;
	private final LoginDao loginDao;
	private final JwtService jwtService;
	private final MobileAuthService authService;
	private final MobileUserService userService;
	private final MobileTaskCompletionService completions;
	private final MobileCapabilityService capabilities;

	public MobileAuthController(LoginService loginService, LoginDao loginDao,
			JwtService jwtService, MobileAuthService authService, MobileUserService userService,
			MobileTaskCompletionService completions) {
		this(loginService, loginDao, jwtService, authService, userService, completions, null);
	}

	@Autowired
	public MobileAuthController(LoginService loginService, LoginDao loginDao,
			JwtService jwtService, MobileAuthService authService, MobileUserService userService,
			MobileTaskCompletionService completions, MobileCapabilityService capabilities) {
		this.loginService = loginService;
		this.loginDao = loginDao;
		this.jwtService = jwtService;
		this.authService = authService;
		this.userService = userService;
		this.completions = completions;
		this.capabilities = capabilities;
	}

	@PostMapping("/login")
	public ResponseEntity<Map<String, Object>> login(@RequestBody MobileLoginRequest request) {
		String companyCode = trimOrEmpty(request.getCompanyCode());
		String username = trimOrEmpty(request.getUsername());
		String password = request.getPassword() == null ? "" : request.getPassword();

		if (companyCode.isEmpty() || username.isEmpty() || password.isEmpty()) {
			return noStore(HttpStatus.BAD_REQUEST, errorBody("invalid_request",
					"companyCode, username, and password are required"));
		}
		if (companyCode.contains("'") || username.contains("'")) {
			return noStore(HttpStatus.UNAUTHORIZED, errorBody("invalid_credentials",
					"Invalid company code, username, or password"));
		}

		JSONArray authArray = loginService.getAuthentication(username, password, companyCode);
		if (authArray == null || authArray.length() == 0) {
			return noStore(HttpStatus.UNAUTHORIZED, errorBody("invalid_credentials",
					"Invalid company code, username, or password"));
		}

		JSONObject auth = authArray.getJSONObject(0);
		String status = auth.optString("STATUS", "Fail");
		if (!"Pass".equals(status)) {
			String message = "nocompanycode".equals(status)
					? "Invalid company code"
					: "Invalid username or password";
			return noStore(HttpStatus.UNAUTHORIZED, errorBody("invalid_credentials", message));
		}

		String role = auth.optString("ROLE", "");
		JSONArray mfaArray = loginDao.checkMFAType(username, role);
		String mfaType = (mfaArray != null && mfaArray.length() > 0)
				? mfaArray.getJSONObject(0).optString("MFA_TYPE", "OFF")
				: "OFF";

		List<String> permissions = parsePermissions(auth.optString("SIDEBARSCOPE", ""));
		String group = trimOrEmpty(auth.optString("GROUP", ""));
		if ("NA".equalsIgnoreCase(group)) {
			group = "";
		}
		MobileUserClaims claims = new MobileUserClaims(
				auth.optString("USERNAME", username),
				auth.optString("FULLNAME", ""),
				role,
				auth.optString("companyname", ""),
				companyCode,
				auth.optString("DESIGNATION", ""),
				auth.optString("BRANCH", ""),
				auth.optString("DEPARTMENT", ""),
				group,
				permissions);

		if (mfaType != null && !"OFF".equalsIgnoreCase(mfaType)) {
			Map<String, Object> mfaBody = new LinkedHashMap<>();
			mfaBody.put("mfaRequired", true);
			mfaBody.put("mfaType", mfaType);
			mfaBody.put("challengeToken", jwtService.generateMfaToken(claims));
			mfaBody.put("username", claims.getUsername());
			mfaBody.put("role", role);
			return noStore(HttpStatus.OK, mfaBody);
		}

		return issueAccessResponse(claims);
	}

	@PostMapping("/verify-otp")
	public ResponseEntity<Map<String, Object>> verifyOtp(@RequestBody MobileVerifyOtpRequest request) {
		String challengeToken = trimOrEmpty(request.getChallengeToken());
		String otp = trimOrEmpty(request.getOtp());
		if (challengeToken.isEmpty() || otp.isEmpty()) {
			return noStore(HttpStatus.BAD_REQUEST, errorBody("invalid_request",
					"challengeToken and otp are required"));
		}

		MobileUserClaims claims;
		try {
			claims = jwtService.parseMfaToken(challengeToken);
		} catch (JwtException | IllegalArgumentException ex) {
			return noStore(HttpStatus.UNAUTHORIZED, errorBody("invalid_challenge",
					"MFA challenge token is invalid or expired"));
		}

		if (!otp.matches("\\d{4,8}") || claims.getUsername().contains("'") || claims.getRole().contains("'")) {
			return noStore(HttpStatus.UNAUTHORIZED, errorBody("invalid_otp", "Invalid verification code"));
		}

		String otpStatus = loginDao.verifyOTP(claims.getUsername(), claims.getRole(), otp);
		if (!"success".equalsIgnoreCase(otpStatus)) {
			return noStore(HttpStatus.UNAUTHORIZED, errorBody("invalid_otp", "Invalid verification code"));
		}

		return issueAccessResponse(claims);
	}

	private ResponseEntity<Map<String, Object>> issueAccessResponse(MobileUserClaims claims) {
		loginService.setactivestatus(claims.getUsername(), "Login");
		return noStore(HttpStatus.OK, buildTokenResponseBody(claims));
	}

	private Map<String, Object> buildTokenResponseBody(MobileUserClaims claims) {
		String token = jwtService.generateToken(claims);
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("token", token);
		body.put("tokenType", "Bearer");
		body.put("expiresIn", jwtService.getExpirationMs());
		body.put("mfaRequired", false);
		body.put("username", claims.getUsername());
		body.put("fullname", claims.getFullname());
		body.put("role", claims.getRole());
		body.put("designation", claims.getDesignation());
		body.put("company", claims.getCompany());
		body.put("companyCode", claims.getCompanyCode());
		body.put("branch", claims.getBranch());
		body.put("department", claims.getDepartment());
		body.put("group", claims.getGroup());
		body.put("permissions", resolvedPermissions(claims));
		return body;
	}

	@GetMapping("/me")
	public ResponseEntity<MobileUserClaims> me(HttpServletRequest request) {
		MobileUserClaims claims = JwtAuthInterceptor.requireUser(request);
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new MobileUserClaims(
				claims.getUsername(), claims.getFullname(), claims.getRole(), claims.getCompany(),
				claims.getCompanyCode(), claims.getDesignation(), claims.getBranch(), claims.getDepartment(),
				claims.getGroup(), resolvedPermissions(claims)));
	}

	private List<String> resolvedPermissions(MobileUserClaims claims) {
		if (capabilities != null) {
			return capabilities.resolvePermissions(claims);
		}
		return completions != null ? completions.permissions(claims) : claims.getPermissions();
	}

	@GetMapping("/profile")
	public ResponseEntity<Map<String, Object>> getProfile(HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(HttpStatus.OK, userService.getOwnProfile(user));
	}

	@PutMapping("/profile")
	public ResponseEntity<Map<String, Object>> updateProfile(
			@RequestBody MobileUpdateProfileRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(HttpStatus.OK, userService.updateOwnProfile(body, user));
	}

	@PostMapping("/refresh")
	public ResponseEntity<Map<String, Object>> refresh(HttpServletRequest request) {
		MobileUserClaims claims = JwtAuthInterceptor.requireUser(request);
		MobileUserClaims refreshedClaims = userService.refreshClaimsFromDb(claims);
		return noStore(HttpStatus.OK, buildTokenResponseBody(refreshedClaims));
	}

	@PostMapping("/logout")
	public ResponseEntity<Map<String, Object>> logout(HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		loginService.setactivestatus(user.getUsername(), "Logout");
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("status", "logged_out");
		body.put("username", user.getUsername());
		return noStore(HttpStatus.OK, body);
	}

	@PostMapping("/change-password")
	public ResponseEntity<Map<String, Object>> changePassword(
			@RequestBody MobileChangePasswordRequest body,
			HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		return noStore(HttpStatus.OK, authService.changePassword(body, user));
	}

	@PostMapping("/forgot-password/request")
	public ResponseEntity<Map<String, Object>> requestForgotPassword(
			@RequestBody MobileForgotPasswordRequest body) {
		return noStore(HttpStatus.OK, authService.requestForgotPasswordOtp(body));
	}

	@PostMapping("/forgot-password/reset")
	public ResponseEntity<Map<String, Object>> resetForgotPassword(
			@RequestBody MobileResetPasswordRequest body) {
		return noStore(HttpStatus.OK, authService.resetPasswordWithOtp(body));
	}

	private static List<String> parsePermissions(String rawScope) {
		List<String> permissions = new ArrayList<>();
		if (rawScope == null || rawScope.trim().isEmpty() || "NA".equalsIgnoreCase(rawScope.trim())) {
			return permissions;
		}
		for (String part : rawScope.split(",")) {
			String trimmed = part.trim();
			if (!trimmed.isEmpty() && !"NA".equalsIgnoreCase(trimmed)) {
				permissions.add(trimmed);
			}
		}
		return permissions;
	}

	private static String trimOrEmpty(String value) {
		return value == null ? "" : value.trim();
	}

	private static Map<String, Object> errorBody(String code, String message) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("error", code);
		body.put("message", message);
		return body;
	}

	private static ResponseEntity<Map<String, Object>> noStore(HttpStatus status, Map<String, Object> body) {
		return ResponseEntity.status(status)
				.cacheControl(CacheControl.noStore())
				.body(body);
	}
}
