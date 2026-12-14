package com.velox.itsm.api;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Encodes and verifies compact, URL-safe, scope-bound exclusive pagination cursors.
 * Output length is bounded between 12 and 128 characters (URL-safe Base64 without padding).
 */
@Component
public class MobileOpaqueCursor {

	static final int MIN_CURSOR_LENGTH = 12;
	static final int MAX_CURSOR_LENGTH = 128;
	private static final String VERSION_PREFIX = "v1.";
	private static final int HMAC_TAG_BYTES = 16;
	private static final Pattern URL_SAFE_PATTERN = Pattern.compile("^[A-Za-z0-9_.-]+$");
	private static final byte[] EPHEMERAL_FALLBACK_KEY = randomKey();

	private final byte[] hmacKey;

	public MobileOpaqueCursor() {
		this("");
	}

	@Autowired
	public MobileOpaqueCursor(@Value("${jwt.secret:}") String secret) {
		this.hmacKey = deriveKey(secret);
	}

	public String encode(int lastId, CursorBinding binding) {
		if (lastId <= 0) {
			throw new IllegalArgumentException("lastId must be positive");
		}
		if (binding == null) {
			throw new IllegalArgumentException("CursorBinding is required");
		}
		String encodedId = Base64.getUrlEncoder().withoutPadding()
				.encodeToString(Integer.toString(lastId).getBytes(StandardCharsets.UTF_8));
		String tag = signTag(lastId, binding);
		String cursor = VERSION_PREFIX + encodedId + "." + tag;
		if (cursor.length() < MIN_CURSOR_LENGTH || cursor.length() > MAX_CURSOR_LENGTH) {
			throw new IllegalStateException("Encoded cursor length out of allowed range: " + cursor.length());
		}
		return cursor;
	}

	public Integer decode(String rawCursor, CursorBinding binding) {
		if (rawCursor == null || rawCursor.trim().isEmpty()) {
			return null;
		}
		if (binding == null) {
			throw new IllegalArgumentException("CursorBinding is required");
		}
		String cursor = rawCursor.trim();
		if (cursor.length() < MIN_CURSOR_LENGTH || cursor.length() > MAX_CURSOR_LENGTH
				|| !URL_SAFE_PATTERN.matcher(cursor).matches()
				|| !cursor.startsWith(VERSION_PREFIX)) {
			throw invalidCursor();
		}
		String remainder = cursor.substring(VERSION_PREFIX.length());
		int sep = remainder.indexOf('.');
		if (sep <= 0 || sep >= remainder.length() - 1 || remainder.indexOf('.', sep + 1) >= 0) {
			throw invalidCursor();
		}
		String encodedId = remainder.substring(0, sep);
		String providedTag = remainder.substring(sep + 1);
		int lastId;
		try {
			byte[] decodedBytes = Base64.getUrlDecoder().decode(encodedId);
			String idText = new String(decodedBytes, StandardCharsets.UTF_8);
			lastId = Integer.parseInt(idText);
			if (lastId <= 0 || !Integer.toString(lastId).equals(idText)) {
				throw invalidCursor();
			}
		} catch (IllegalArgumentException ex) {
			throw invalidCursor();
		}
		String expectedTag = signTag(lastId, binding);
		if (!MessageDigest.isEqual(
				expectedTag.getBytes(StandardCharsets.UTF_8),
				providedTag.getBytes(StandardCharsets.UTF_8))) {
			throw invalidCursor();
		}
		return lastId;
	}

	private String signTag(int lastId, CursorBinding binding) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(hmacKey, "HmacSHA256"));
			byte[] digest = mac.doFinal((binding.canonical() + "|" + lastId).getBytes(StandardCharsets.UTF_8));
			byte[] truncated = new byte[HMAC_TAG_BYTES];
			System.arraycopy(digest, 0, truncated, 0, HMAC_TAG_BYTES);
			return Base64.getUrlEncoder().withoutPadding().encodeToString(truncated);
		} catch (Exception ex) {
			throw new IllegalStateException("Unable to compute cursor HMAC", ex);
		}
	}

	private static MobileApiException invalidCursor() {
		return new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_cursor",
				"cursor is invalid or out of scope");
	}

	private static byte[] deriveKey(String secret) {
		String trimmed = secret == null ? "" : secret.trim();
		if (trimmed.isEmpty()) {
			return EPHEMERAL_FALLBACK_KEY;
		}
		try {
			return MessageDigest.getInstance("SHA-256")
					.digest(("scm-mobile-cursor|" + trimmed).getBytes(StandardCharsets.UTF_8));
		} catch (Exception ex) {
			throw new IllegalStateException("SHA-256 is unavailable", ex);
		}
	}

	private static byte[] randomKey() {
		byte[] key = new byte[32];
		new SecureRandom().nextBytes(key);
		return key;
	}

	public static final class CursorBinding {
		private final String company;
		private final int actorLoginId;
		private final String scope;
		private final Integer projectId;
		private final Integer taskId;
		private final Integer assigneeId;
		private final String query;

		public CursorBinding(String company, int actorLoginId, String scope,
				Integer projectId, Integer taskId, Integer assigneeId, String query) {
			this.company = normalize(company).toLowerCase(Locale.ROOT);
			this.actorLoginId = actorLoginId;
			this.scope = normalize(scope).toLowerCase(Locale.ROOT);
			this.projectId = projectId;
			this.taskId = taskId;
			this.assigneeId = assigneeId;
			this.query = normalize(query).toLowerCase(Locale.ROOT);
		}

		public static CursorBinding forDirectory(String company, int actorLoginId, String scope) {
			return forDirectory(company, actorLoginId, scope, null);
		}

		public static CursorBinding forDirectory(String company, int actorLoginId, String scope, String query) {
			return new CursorBinding(company, actorLoginId, scope, null, null, null, query);
		}

		public static CursorBinding forProjectTeam(String company, int actorLoginId, int projectId) {
			return forProjectTeam(company, actorLoginId, projectId, null);
		}

		public static CursorBinding forProjectTeam(String company, int actorLoginId, int projectId, String query) {
			return new CursorBinding(company, actorLoginId, "project.team", projectId, null, null, query);
		}

		public static CursorBinding forProjectTasks(String company, int actorLoginId, int projectId,
				Integer assigneeId, String query) {
			return new CursorBinding(company, actorLoginId, "project.tasks", projectId, null, assigneeId, query);
		}

		public static CursorBinding forAssignOptions(String company, int actorLoginId, String scope,
				Integer projectId, Integer taskId, String query) {
			return new CursorBinding(company, actorLoginId, "assign.options:" + normalize(scope),
					projectId, taskId, null, query);
		}

		public static CursorBinding forDocumentPeopleOptions(String company, int actorLoginId, String purpose,
				Integer projectId, Integer recordId, String query) {
			return new CursorBinding(company, actorLoginId, "documents.people-options:" + normalize(purpose),
					projectId, recordId, null, query);
		}

		public static CursorBinding forStaffingOptions(String company, int actorLoginId, String role,
				Integer projectManagerId, Integer projectId, String query) {
			String scopeKey = "staffing.options:" + normalize(role)
					+ ":pm=" + (projectManagerId == null ? "" : projectManagerId);
			return new CursorBinding(company, actorLoginId, scopeKey, projectId, null, null, query);
		}

		String canonical() {
			return company + "|" + actorLoginId + "|" + scope
					+ "|" + (projectId == null ? "" : projectId)
					+ "|" + (taskId == null ? "" : taskId)
					+ "|" + (assigneeId == null ? "" : assigneeId)
					+ "|" + query.length() + ":" + query;
		}

		private static String normalize(String value) {
			return value == null ? "" : value.trim();
		}
	}
}
