package com.velox.itsm.api;

public class MobileWorkLogRequest {

	private String note;
	private Long revision;

	public String getNote() {
		return note;
	}

	public void setNote(String note) {
		this.note = note;
	}

	public Long getRevision() { return revision; }
	public void setRevision(Long revision) { this.revision = revision; }
}
