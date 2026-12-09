package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.nonEmptyOr;
import static com.velox.itsm.api.MobileApiResponses.trim;

import java.util.LinkedHashMap;
import java.util.Map;

import org.hibernate.Query;
import org.hibernate.Session;
import org.springframework.http.HttpStatus;

/**
 * Shared CRUD validation, ID allocation, and field extraction helpers for Admin mobile services.
 */
final class MobileAdminSupport {

	private MobileAdminSupport() {
	}

	static <T> T requireEntity(Session session, Class<T> type, int id, String notFoundMessage) {
		T entity = session.get(type, id);
		if (entity == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "not_found", notFoundMessage);
		}
		return entity;
	}

	static void ensureNoDuplicate(Session session, String hql, String paramName, String value, String message) {
		Query query = session.createQuery(hql);
		query.setParameter(paramName, value);
		query.setMaxResults(1);
		if (!query.list().isEmpty()) {
			throw new MobileApiException(HttpStatus.CONFLICT, "duplicate_record", message);
		}
	}

	static int nextId(Session session, String entityName, String idField) {
		Integer maxId = (Integer) session
				.createQuery("SELECT MAX(" + idField + ") FROM " + entityName)
				.uniqueResult();
		return maxId == null ? 1 : maxId + 1;
	}

	static boolean hasField(Map<String, Object> body, String key) {
		return body != null && body.containsKey(key);
	}

	static String reqField(Map<String, Object> body, String key) {
		if (body == null || body.get(key) == null || trim(String.valueOf(body.get(key))).isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", key + " is required");
		}
		return trim(String.valueOf(body.get(key)));
	}

	static String optField(Map<String, Object> body, String key, String fallback) {
		if (body == null || body.get(key) == null) {
			return fallback;
		}
		return nonEmptyOr(String.valueOf(body.get(key)), fallback);
	}

	static int optInt(Map<String, Object> body, String key, int fallback) {
		if (body == null || body.get(key) == null) {
			return fallback;
		}
		Object raw = body.get(key);
		if (raw instanceof Number) {
			return ((Number) raw).intValue();
		}
		String s = trim(String.valueOf(raw));
		if (s.isEmpty()) {
			return fallback;
		}
		try {
			return Integer.parseInt(s);
		} catch (NumberFormatException ex) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					key + " must be an integer");
		}
	}

	static Map<String, Object> deletedId(int id) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", id);
		map.put("deleted", true);
		return map;
	}

	static String formatDuration(int days, int hours, int minutes, int seconds) {
		return days + "d " + hours + "h " + minutes + "m " + seconds + "s";
	}

	static long totalSeconds(int days, int hours, int minutes, int seconds) {
		return ((long) days * 86400L) + ((long) hours * 3600L) + ((long) minutes * 60L) + seconds;
	}
}
