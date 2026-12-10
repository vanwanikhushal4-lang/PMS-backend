package com.velox.itsm.model;

import java.time.LocalDateTime;
import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.Id;
import javax.persistence.Table;

/** API-owned company and stable project-role links without changing legacy ProjectData. */
@Entity
@Table(name = "MOBILE_PROJECT_API_STATE")
public class MobileProjectApiState {
	@Id @Column(name = "PROJECT_SR_NO") private int projectSrNo;
	@Column(name = "COMPANY", nullable = false, length = 191) private String company;
	@Column(name = "PROJECT_MANAGER_LOGINID", nullable = false) private int projectManagerLoginId;
	@Column(name = "TEAM_LEAD_LOGINID") private Integer teamLeadLoginId;
	@Column(name = "CREATED_AT", nullable = false) private LocalDateTime createdAt;
	@Column(name = "UPDATED_AT", nullable = false) private LocalDateTime updatedAt;
	public int getProjectSrNo() { return projectSrNo; }
	public void setProjectSrNo(int projectSrNo) { this.projectSrNo = projectSrNo; }
	public String getCompany() { return company; }
	public void setCompany(String company) { this.company = company; }
	public int getProjectManagerLoginId() { return projectManagerLoginId; }
	public void setProjectManagerLoginId(int projectManagerLoginId) { this.projectManagerLoginId = projectManagerLoginId; }
	public Integer getTeamLeadLoginId() { return teamLeadLoginId; }
	public void setTeamLeadLoginId(Integer teamLeadLoginId) { this.teamLeadLoginId = teamLeadLoginId; }
	public LocalDateTime getCreatedAt() { return createdAt; }
	public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
	public LocalDateTime getUpdatedAt() { return updatedAt; }
	public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
