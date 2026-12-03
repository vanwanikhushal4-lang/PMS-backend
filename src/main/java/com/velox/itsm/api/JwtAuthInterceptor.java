package com.velox.itsm.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import io.jsonwebtoken.JwtException;

/**
 * Validates JWT bearer tokens on protected mobile API routes.
 */
@Component
public class JwtAuthInterceptor implements HandlerInterceptor {

	public static final String REQUEST_USER_ATTR = "mobileUser";
	private static final String BEARER_PREFIX = "Bearer ";

	private final JwtService jwtService;

	public JwtAuthInterceptor(JwtService jwtService) {
		this.jwtService = jwtService;
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
			throws Exception {
		if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
			return true;
		}
		String header = request.getHeader("Authorization");
		if (header == null || !header.startsWith(BEARER_PREFIX)) {
			writeUnauthorized(response, "Missing Bearer token");
			return false;
		}
		String token = header.substring(BEARER_PREFIX.length()).trim();
		if (token.isEmpty()) {
			writeUnauthorized(response, "Empty Bearer token");
			return false;
		}
		try {
			MobileUserClaims claims = jwtService.parseToken(token);
			request.setAttribute(REQUEST_USER_ATTR, claims);
			return true;
		} catch (JwtException | IllegalArgumentException ex) {
			writeUnauthorized(response, "Invalid or expired token");
			return false;
		}
	}

	public static MobileUserClaims requireUser(HttpServletRequest request) {
		Object attr = request.getAttribute(REQUEST_USER_ATTR);
		if (!(attr instanceof MobileUserClaims)) {
			throw new IllegalStateException("Authenticated mobile user is missing from request");
		}
		return (MobileUserClaims) attr;
	}

	private static void writeUnauthorized(HttpServletResponse response, String message) throws IOException {
		response.setStatus(HttpStatus.UNAUTHORIZED.value());
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setHeader("Cache-Control", "no-store");
		response.getWriter().write("{\"error\":\"unauthorized\",\"message\":\"" + escapeJson(message) + "\"}");
	}

	private static String escapeJson(String value) {
		return value.replace("\\", "\\\\").replace("\"", "\\\"");
	}
}
