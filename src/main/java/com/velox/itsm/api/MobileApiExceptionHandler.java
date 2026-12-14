package com.velox.itsm.api;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/**
 * Ensures mobile REST endpoints return structured JSON errors instead of JSP error pages.
 */
@RestControllerAdvice(basePackages = "com.velox.itsm.api")
public class MobileApiExceptionHandler {

	@ExceptionHandler(MobileApiException.class)
	public ResponseEntity<Map<String, Object>> handleMobileApi(MobileApiException ex) {
		return error(ex.getStatus(), ex.getErrorCode(), ex.getMessage());
	}

	@ExceptionHandler({ HttpMessageNotReadableException.class, MissingServletRequestParameterException.class,
			MissingRequestHeaderException.class,
			MethodArgumentTypeMismatchException.class, MissingServletRequestPartException.class })
	public ResponseEntity<Map<String, Object>> handleBadRequest(Exception ex) {
		return error(HttpStatus.BAD_REQUEST, "invalid_request", "Invalid request parameters or payload");
	}

	@ExceptionHandler(MaxUploadSizeExceededException.class)
	public ResponseEntity<Map<String, Object>> handleMaxUpload(MaxUploadSizeExceededException ex) {
		return error(HttpStatus.PAYLOAD_TOO_LARGE, "file_too_large", "Uploaded file exceeds size limit");
	}

	@ExceptionHandler(IllegalArgumentException.class)
	public ResponseEntity<Map<String, Object>> handleIllegalArgument(IllegalArgumentException ex) {
		return error(HttpStatus.BAD_REQUEST, "invalid_request", ex.getMessage());
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex) {
		return error(HttpStatus.INTERNAL_SERVER_ERROR, "server_error", "Unexpected server error");
	}

	private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String code, String message) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("error", code);
		body.put("message", message);
		return ResponseEntity.status(status).body(body);
	}
}
