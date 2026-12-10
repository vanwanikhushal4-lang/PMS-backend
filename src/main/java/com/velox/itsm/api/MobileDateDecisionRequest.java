package com.velox.itsm.api;

public class MobileDateDecisionRequest {

	private String decision;
	private String reason;
	private Long revision;

	public String getDecision() {
		return decision;
	}

	public void setDecision(String decision) {
		this.decision = decision;
	}

	public String getReason() {
		return reason;
	}

	public void setReason(String reason) {
		this.reason = reason;
	}

	public Long getRevision() { return revision; }
	public void setRevision(Long revision) { this.revision = revision; }
}
