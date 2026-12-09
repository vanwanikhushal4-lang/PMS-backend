package com.velox.itsm.api;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;

/**
 * Issues and verifies HS256 JWT access tokens for mobile clients.
 */
@Service
public class JwtService {

	private static final String CLAIM_PURPOSE = "purpose";
	private static final String PURPOSE_ACCESS = "access";
	private static final String PURPOSE_MFA = "mfa";
	private static final long MFA_TTL_MS = 5 * 60_000L;

	private final Key signingKey;
	private final long expirationMs;

	@Autowired
	public JwtService(
			@Value("${jwt.secret:}") String secret,
			@Value("${jwt.expiration-ms:86400000}") long expirationMs) {
		if (secret == null || secret.trim().isEmpty()) {
			throw new IllegalStateException("jwt.secret must be configured");
		}
		if (expirationMs <= 0) {
			throw new IllegalStateException("jwt.expiration-ms must be positive");
		}
		byte[] keyBytes = decodeKey(secret.trim());
		if (keyBytes.length < 32) {
			throw new IllegalStateException("jwt.secret must be at least 256 bits (32 bytes)");
		}
		this.signingKey = Keys.hmacShaKeyFor(keyBytes);
		this.expirationMs = expirationMs;
	}

	private static byte[] decodeKey(String secret) {
		if (secret.length() >= 43 && secret.matches("^[A-Za-z0-9+/=]+$")) {
			try {
				return Decoders.BASE64.decode(secret);
			} catch (IllegalArgumentException ignored) {
				// Fall back to raw UTF-8 bytes if not valid Base64.
			}
		}
		return secret.getBytes(StandardCharsets.UTF_8);
	}

	public String generateToken(MobileUserClaims user) {
		return buildToken(user, PURPOSE_ACCESS, expirationMs);
	}

	public String generateMfaToken(MobileUserClaims user) {
		return buildToken(user, PURPOSE_MFA, MFA_TTL_MS);
	}

	public MobileUserClaims parseToken(String token) {
		return parseTokenWithPurpose(token, PURPOSE_ACCESS);
	}

	public MobileUserClaims parseMfaToken(String token) {
		return parseTokenWithPurpose(token, PURPOSE_MFA);
	}

	private String buildToken(MobileUserClaims user, String purpose, long ttlMs) {
		Date now = new Date();
		Date expiry = new Date(now.getTime() + ttlMs);
		return Jwts.builder()
				.setSubject(user.getUsername())
				.setIssuedAt(now)
				.setExpiration(expiry)
				.claim(CLAIM_PURPOSE, purpose)
				.claim("fullname", user.getFullname())
				.claim("role", user.getRole())
				.claim("company", user.getCompany())
				.claim("companyCode", user.getCompanyCode())
				.claim("designation", user.getDesignation())
				.claim("branch", user.getBranch())
				.claim("department", user.getDepartment())
				.claim("group", user.getGroup())
				.claim("permissions", user.getPermissions())
				.signWith(signingKey, SignatureAlgorithm.HS256)
				.compact();
	}

	private MobileUserClaims parseTokenWithPurpose(String token, String expectedPurpose) {
		Claims claims = Jwts.parserBuilder()
				.setSigningKey(signingKey)
				.build()
				.parseClaimsJws(token)
				.getBody();
		if (!expectedPurpose.equals(claims.get(CLAIM_PURPOSE, String.class))) {
			throw new IllegalArgumentException("Invalid token purpose");
		}
		List<String> permissions = new ArrayList<>();
		Object rawPermissions = claims.get("permissions");
		if (rawPermissions instanceof List<?>) {
			for (Object item : (List<?>) rawPermissions) {
				if (item != null) {
					permissions.add(String.valueOf(item));
				}
			}
		}
		return new MobileUserClaims(
				claims.getSubject(),
				claims.get("fullname", String.class),
				claims.get("role", String.class),
				claims.get("company", String.class),
				claims.get("companyCode", String.class),
				claims.get("designation", String.class),
				claims.get("branch", String.class),
				claims.get("department", String.class),
				claims.get("group", String.class),
				permissions);
	}

	public long getExpirationMs() {
		return expirationMs;
	}
}
