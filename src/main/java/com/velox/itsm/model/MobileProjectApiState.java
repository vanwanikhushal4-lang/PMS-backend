package com.velox.itsm.model;

import java.time.LocalDateTime;
import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.Id;
import javax.persistence.Table;
import javax.persistence.UniqueConstraint;

/** API-owned company, staffing revision, create-idempotency, and stable project-role links without changing legacy ProjectData. */
@Entity
@Table(name = "MOBILE_PROJECT_API_STATE", uniqueConstraints = {
		@UniqueConstraint(name = "UK_MOBILE_PROJECT_IDEMPOTENCY", columnNames = { "COMPANY", "ACTOR_LOGINID", "IDEMPOTENCY_KEY" })
})
public class MobileProjectApiState {
	@Id @Column(name = "PROJECT_SR_NO") private int projectSrNo;
	@Column(name = "COMPANY", nullable = false, length = 191) private String company;
	@Column(name = "ACTOR_LOGINID") private Integer actorLoginId;
	@Column(name = "PROJECT_MANAGER_LOGINID", nullable = false) private int projectManagerLoginId;
	@Column(name = "TEAM_LEAD_LOGINID") private Integer teamLeadLoginId;
	@Column(name = "IDEMPOTENCY_KEY", length = 128) private String idempotencyKey;
	@Column(name = "PAYLOAD_HASH", length = 64) private String payloadHash;
	@Column(name = "REVISION", nullable = false) private long revision = 1L;
	@Column(name = "CREATED_AT", nullable = false) private LocalDateTime createdAt;
	@Column(name = "UPDATED_AT", nullable = false) private LocalDateTime updatedAt;

	public int getProjectSrNo() { return projectSrNo; }
	public void setProjectSrNo(int projectSrNo) { this.projectSrNo = projectSrNo; }
	public String getCompany() { return company; }
	public void setCompany(String company) { this.company = company; }
	public Integer getActorLoginId() { return actorLoginId; }
	public void setActorLoginId(Integer actorLoginId) { this.actorLoginId = actorLoginId; }
	public int getProjectManagerLoginId() { return projectManagerLoginId; }
	public void setProjectManagerLoginId(int projectManagerLoginId) { this.projectManagerLoginId = projectManagerLoginId; }
	public Integer getTeamLeadLoginId() { return teamLeadLoginId; }
	public void setTeamLeadLoginId(Integer teamLeadLoginId) { this.teamLeadLoginId = teamLeadLoginId; }
	public String getIdempotencyKey() { return idempotencyKey; }
	public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
	public String getPayloadHash() { return payloadHash; }
	public void setPayloadHash(String payloadHash) { this.payloadHash = payloadHash; }
	public long getRevision() { return revision; }
	public void setRevision(long revision) { this.revision = revision; }
	public LocalDateTime getCreatedAt() { return createdAt; }
	public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
	public LocalDateTime getUpdatedAt() { return updatedAt; }
	public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
