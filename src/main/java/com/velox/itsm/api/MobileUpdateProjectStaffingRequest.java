package com.velox.itsm.api;

public class MobileUpdateProjectStaffingRequest {

	private String teamLeadId;
	private Long revision;

	public String getTeamLeadId() {
		return teamLeadId;
	}

	public void setTeamLeadId(String teamLeadId) {
		this.teamLeadId = teamLeadId;
	}

	public Long getRevision() {
		return revision;
	}

	public void setRevision(Long revision) {
		this.revision = revision;
	}
}
