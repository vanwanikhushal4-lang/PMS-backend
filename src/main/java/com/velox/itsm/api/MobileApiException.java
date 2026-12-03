package com.velox.itsm.api;

import org.springframework.http.HttpStatus;

/**
 * Domain exception for mobile REST endpoints mapped to structured JSON error responses.
 */
public class MobileApiException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	private final HttpStatus status;
	private final String errorCode;

	public MobileApiException(HttpStatus status, String errorCode, String message) {
		super(message);
		this.status = status;
		this.errorCode = errorCode;
	}

	public HttpStatus getStatus() {
		return status;
	}

	public String getErrorCode() {
		return errorCode;
	}
}
