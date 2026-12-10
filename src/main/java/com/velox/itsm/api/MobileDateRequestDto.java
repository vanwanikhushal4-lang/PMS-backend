package com.velox.itsm.api;

public class MobileDateRequestDto {

	private String startDate;
	private String endDate;
	private String reason;
	private Long revision;

	public String getStartDate() {
		return startDate;
	}

	public void setStartDate(String startDate) {
		this.startDate = startDate;
	}

	public String getEndDate() {
		return endDate;
	}

	public void setEndDate(String endDate) {
		this.endDate = endDate;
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
