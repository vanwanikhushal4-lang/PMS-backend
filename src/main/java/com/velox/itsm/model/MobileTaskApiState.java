package com.velox.itsm.model;

import java.time.LocalDateTime;
import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.Id;
import javax.persistence.Table;
import javax.persistence.UniqueConstraint;

/** API-only task revision and create-idempotency state; legacy task columns stay untouched. */
@Entity
@Table(name = "MOBILE_TASK_API_STATE", uniqueConstraints = {
		@UniqueConstraint(name = "UK_MOBILE_TASK_IDEMPOTENCY", columnNames = { "COMPANY", "ACTOR_LOGINID", "IDEMPOTENCY_KEY" })
})
public class MobileTaskApiState {
	@Id @Column(name = "TASK_SR_NO") private int taskSrNo;
	@Column(name = "COMPANY", nullable = false, length = 191) private String company;
	@Column(name = "ACTOR_LOGINID", nullable = false) private int actorLoginId;
	@Column(name = "ASSIGNEE_LOGINID") private Integer assigneeLoginId;
	@Column(name = "IDEMPOTENCY_KEY", length = 128) private String idempotencyKey;
	@Column(name = "PAYLOAD_HASH", length = 64) private String payloadHash;
	@Column(name = "REVISION", nullable = false) private long revision;
	@Column(name = "CREATED_AT", nullable = false) private LocalDateTime createdAt;
	@Column(name = "UPDATED_AT", nullable = false) private LocalDateTime updatedAt;
	public int getTaskSrNo() { return taskSrNo; }
	public void setTaskSrNo(int taskSrNo) { this.taskSrNo = taskSrNo; }
	public String getCompany() { return company; }
	public void setCompany(String company) { this.company = company; }
	public int getActorLoginId() { return actorLoginId; }
	public void setActorLoginId(int actorLoginId) { this.actorLoginId = actorLoginId; }
	public Integer getAssigneeLoginId() { return assigneeLoginId; }
	public void setAssigneeLoginId(Integer assigneeLoginId) { this.assigneeLoginId = assigneeLoginId; }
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
