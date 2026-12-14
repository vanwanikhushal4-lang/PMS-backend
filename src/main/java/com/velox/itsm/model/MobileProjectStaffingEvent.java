package com.velox.itsm.model;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Objects;
import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.Id;
import javax.persistence.IdClass;
import javax.persistence.Table;
import javax.persistence.UniqueConstraint;

/** Audited, idempotent staffing mutation events for MOBILE_PROJECT_API_STATE. */
@Entity
@IdClass(MobileProjectStaffingEvent.Key.class)
@Table(name = "mobile_project_staffing_event", uniqueConstraints = {
		@UniqueConstraint(name = "uk_project_staffing_request", columnNames = { "project_sr_no", "company", "actor_loginid", "idempotency_key" })
})
public class MobileProjectStaffingEvent {

	@Id
	@Column(name = "project_sr_no", nullable = false)
	private int projectSrNo;

	@Id
	@Column(name = "revision", nullable = false)
	private long revision;

	@Column(name = "company", nullable = false, length = 191)
	private String company;

	@Column(name = "actor_loginid", nullable = false)
	private int actorLoginId;

	@Column(name = "project_manager_loginid", nullable = false)
	private int projectManagerLoginId;

	@Column(name = "previous_team_lead_loginid")
	private Integer previousTeamLeadLoginId;

	@Column(name = "team_lead_loginid")
	private Integer teamLeadLoginId;

	@Column(name = "idempotency_key", nullable = false, length = 128)
	private String idempotencyKey;

	@Column(name = "payload_hash", nullable = false, length = 64)
	private String payloadHash;

	@Column(name = "created_at", nullable = false)
	private LocalDateTime createdAt;

	public int getProjectSrNo() { return projectSrNo; }
	public void setProjectSrNo(int projectSrNo) { this.projectSrNo = projectSrNo; }
	public long getRevision() { return revision; }
	public void setRevision(long revision) { this.revision = revision; }
	public String getCompany() { return company; }
	public void setCompany(String company) { this.company = company; }
	public int getActorLoginId() { return actorLoginId; }
	public void setActorLoginId(int actorLoginId) { this.actorLoginId = actorLoginId; }
	public int getProjectManagerLoginId() { return projectManagerLoginId; }
	public void setProjectManagerLoginId(int projectManagerLoginId) { this.projectManagerLoginId = projectManagerLoginId; }
	public Integer getPreviousTeamLeadLoginId() { return previousTeamLeadLoginId; }
	public void setPreviousTeamLeadLoginId(Integer previousTeamLeadLoginId) { this.previousTeamLeadLoginId = previousTeamLeadLoginId; }
	public Integer getTeamLeadLoginId() { return teamLeadLoginId; }
	public void setTeamLeadLoginId(Integer teamLeadLoginId) { this.teamLeadLoginId = teamLeadLoginId; }
	public String getIdempotencyKey() { return idempotencyKey; }
	public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
	public String getPayloadHash() { return payloadHash; }
	public void setPayloadHash(String payloadHash) { this.payloadHash = payloadHash; }
	public LocalDateTime getCreatedAt() { return createdAt; }
	public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

	public static class Key implements Serializable {
		private static final long serialVersionUID = 1L;
		private int projectSrNo;
		private long revision;

		public Key() {
		}

		public Key(int projectSrNo, long revision) {
			this.projectSrNo = projectSrNo;
			this.revision = revision;
		}

		@Override
		public boolean equals(Object o) {
			if (this == o) return true;
			if (!(o instanceof Key)) return false;
			Key key = (Key) o;
			return projectSrNo == key.projectSrNo && revision == key.revision;
		}

		@Override
		public int hashCode() {
			return Objects.hash(projectSrNo, revision);
		}
	}
}
