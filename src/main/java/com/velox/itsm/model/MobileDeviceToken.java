package com.velox.itsm.model;

import java.time.LocalDateTime;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.Table;

@Entity
@Table(name = "MOBILE_DEVICE_TOKEN")
public class MobileDeviceToken {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "SR_NO")
	private long srNo;

	@Column(name = "COMPANY", nullable = false, length = 500)
	private String company;
	@Column(name = "LOGINID", nullable = false)
	private int loginId;
	@Column(name = "TOKEN_HASH", nullable = false, length = 64, unique = true)
	private String tokenHash;
	@Column(name = "DEVICE_TOKEN", nullable = false, length = 2000)
	private String deviceToken;
	@Column(name = "PLATFORM", nullable = false, length = 32)
	private String platform;
	@Column(name = "ACTIVE_STATUS", nullable = false, length = 16)
	private String activeStatus;
	@Column(name = "CREATED_AT", nullable = false)
	private LocalDateTime createdAt;
	@Column(name = "UPDATED_AT", nullable = false)
	private LocalDateTime updatedAt;

	public long getSrNo() { return srNo; }
	public void setSrNo(long srNo) { this.srNo = srNo; }
	public String getCompany() { return company; }
	public void setCompany(String company) { this.company = company; }
	public int getLoginId() { return loginId; }
	public void setLoginId(int loginId) { this.loginId = loginId; }
	public String getTokenHash() { return tokenHash; }
	public void setTokenHash(String tokenHash) { this.tokenHash = tokenHash; }
	public String getDeviceToken() { return deviceToken; }
	public void setDeviceToken(String deviceToken) { this.deviceToken = deviceToken; }
	public String getPlatform() { return platform; }
	public void setPlatform(String platform) { this.platform = platform; }
	public String getActiveStatus() { return activeStatus; }
	public void setActiveStatus(String activeStatus) { this.activeStatus = activeStatus; }
	public LocalDateTime getCreatedAt() { return createdAt; }
	public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
	public LocalDateTime getUpdatedAt() { return updatedAt; }
	public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
