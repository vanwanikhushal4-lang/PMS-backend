package com.velox.itsm.api;

import java.util.Locale;

import javax.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;

/**
 * Centralized role, sidebar-scope, and group authorization helpers for mobile REST controllers.
 */
public final class MobileRoleGuard {

	private MobileRoleGuard() {
	}

	public static MobileUserClaims requireAuthenticated(HttpServletRequest request) {
		return JwtAuthInterceptor.requireUser(request);
	}

	public static MobileUserClaims requireAdmin(HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		if (!hasRole(user, "Admin")) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", "Admin role is required");
		}
		return user;
	}

	public static MobileUserClaims requirePmsReportAccess(HttpServletRequest request) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		if (!MobileReportingLine.isReportViewerRole(user.getRole())) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Admin, MD, Project Manager, or Team Lead role is required");
		}
		return user;
	}

	public static MobileUserClaims requireAnyRole(HttpServletRequest request, String... allowedRoles) {
		MobileUserClaims user = JwtAuthInterceptor.requireUser(request);
		if (allowedRoles == null || allowedRoles.length == 0) {
			return user;
		}
		for (String role : allowedRoles) {
			if (hasRole(user, role)) {
				return user;
			}
		}
		throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
				"Your role is not authorized for this action");
	}

	public static boolean hasRole(MobileUserClaims user, String expectedRole) {
		if (user == null || expectedRole == null) {
			return false;
		}
		String actual = user.getRole() == null ? "" : user.getRole().trim();
		return actual.equalsIgnoreCase(expectedRole.trim());
	}

	public static boolean hasPermission(MobileUserClaims user, String scopeToken) {
		if (user == null || scopeToken == null || scopeToken.trim().isEmpty()) {
			return false;
		}
		String target = scopeToken.trim().toLowerCase(Locale.ROOT);
		for (String perm : user.getPermissions()) {
			if (perm != null && perm.trim().toLowerCase(Locale.ROOT).equals(target)) {
				return true;
			}
		}
		return false;
	}

	public static boolean hasGroup(MobileUserClaims user, String expectedGroup) {
		if (user == null || expectedGroup == null || expectedGroup.trim().isEmpty()) {
			return false;
		}
		String rawGroup = user.getGroup() == null ? "" : user.getGroup();
		String target = expectedGroup.trim().toLowerCase(Locale.ROOT);
		for (String part : rawGroup.split(",")) {
			if (part.trim().toLowerCase(Locale.ROOT).equals(target)) {
				return true;
			}
		}
		return false;
	}
}
