package com.velox.itsm.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Shared JSON response and normalization helpers for mobile REST endpoints.
 */
final class MobileApiResponses {

	private MobileApiResponses() {
	}

	static ResponseEntity<Map<String, Object>> okItems(List<Map<String, Object>> items) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("status", "success");
		body.put("count", items.size());
		body.put("items", items);
		return ok(body);
	}

	static ResponseEntity<Map<String, Object>> okData(Object data) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("status", "success");
		body.put("data", data);
		return ok(body);
	}

	static ResponseEntity<Map<String, Object>> okMessage(String message, Object data) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("status", "success");
		body.put("message", message);
		if (data != null) {
			body.put("data", data);
		}
		return ok(body);
	}

	static ResponseEntity<Map<String, Object>> createdData(String message, Object data) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("status", "success");
		body.put("message", message);
		body.put("data", data);
		return ResponseEntity.status(HttpStatus.CREATED)
				.cacheControl(CacheControl.noStore())
				.body(body);
	}

	static ResponseEntity<Map<String, Object>> ok(Map<String, Object> body) {
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(body);
	}

	static String trim(String value) {
		return value == null ? "" : value.trim();
	}

	static String nonEmptyOr(String value, String fallback) {
		String trimmed = trim(value);
		return (trimmed.isEmpty() || "undefined".equalsIgnoreCase(trimmed)) ? fallback : trimmed;
	}

	static String requireNonBlank(String value, String fieldName) {
		String trimmed = trim(value);
		if (trimmed.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					fieldName + " is required");
		}
		return trimmed;
	}
}
