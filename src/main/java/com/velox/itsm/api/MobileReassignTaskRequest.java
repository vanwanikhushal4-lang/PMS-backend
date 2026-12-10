package com.velox.itsm.api;

public class MobileReassignTaskRequest {

	private String assignedTo;
	private String assigneeId;
	private Long revision;

	public String getAssignedTo() {
		return assignedTo;
	}

	public void setAssignedTo(String assignedTo) {
		this.assignedTo = assignedTo;
	}
	public String getAssigneeId() { return assigneeId; }
	public void setAssigneeId(String assigneeId) { this.assigneeId = assigneeId; }
	public Long getRevision() { return revision; }
	public void setRevision(Long revision) { this.revision = revision; }
}
