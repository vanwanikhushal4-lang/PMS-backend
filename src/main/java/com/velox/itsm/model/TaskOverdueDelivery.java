package com.velox.itsm.model;

import java.time.LocalDateTime;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.Table;

@Entity
@Table(name = "TASK_OVERDUE_DELIVERY")
public class TaskOverdueDelivery {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "SR_NO")
	private long srNo;

	@Column(name = "EVENT_KEY", nullable = false, length = 64, unique = true)
	private String eventKey;
	@Column(name = "COMPANY", nullable = false, length = 500)
	private String company;
	@Column(name = "TASK_SR_NO", nullable = false)
	private int taskSrNo;
	@Column(name = "TASK_KEY", nullable = false, length = 500)
	private String taskKey;
	@Column(name = "DUE_AT", nullable = false)
	private LocalDateTime dueAt;
	@Column(name = "DEADLINE_KEY", nullable = false, length = 64)
	private String deadlineKey;
	@Column(name = "STAGE", nullable = false, length = 40)
	private String stage;
	@Column(name = "RECIPIENT_KEY", nullable = false, length = 500)
	private String recipientKey;
	@Column(name = "RECIPIENT_LOGINID")
	private Integer recipientLoginId;
	@Column(name = "RECIPIENT_NAME", length = 500)
	private String recipientName;
	@Column(name = "RECIPIENT_EMAIL", length = 500)
	private String recipientEmail;
	@Column(name = "CHANNEL", nullable = false, length = 16)
	private String channel;
	@Column(name = "DELIVERY_STATUS", nullable = false, length = 24)
	private String deliveryStatus;
	@Column(name = "MESSAGE", length = 1000)
	private String message;
	@Column(name = "ATTEMPTS", nullable = false)
	private int attempts;
	@Column(name = "LAST_ERROR", length = 500)
	private String lastError;
	@Column(name = "LAST_ATTEMPT_AT")
	private LocalDateTime lastAttemptAt;
	@Column(name = "RETRY_AT")
	private LocalDateTime retryAt;
	@Column(name = "DELIVERED_AT")
	private LocalDateTime deliveredAt;
	@Column(name = "PUSH_RECEIPT_ID", length = 128)
	private String pushReceiptId;
	@Column(name = "CREATED_AT", nullable = false)
	private LocalDateTime createdAt;
	@Column(name = "UPDATED_AT", nullable = false)
	private LocalDateTime updatedAt;

	public long getSrNo() { return srNo; }
	public void setSrNo(long srNo) { this.srNo = srNo; }
	public String getEventKey() { return eventKey; }
	public void setEventKey(String eventKey) { this.eventKey = eventKey; }
	public String getCompany() { return company; }
	public void setCompany(String company) { this.company = company; }
	public int getTaskSrNo() { return taskSrNo; }
	public void setTaskSrNo(int taskSrNo) { this.taskSrNo = taskSrNo; }
	public String getTaskKey() { return taskKey; }
	public void setTaskKey(String taskKey) { this.taskKey = taskKey; }
	public LocalDateTime getDueAt() { return dueAt; }
	public void setDueAt(LocalDateTime dueAt) { this.dueAt = dueAt; }
	public String getDeadlineKey() { return deadlineKey; }
	public void setDeadlineKey(String deadlineKey) { this.deadlineKey = deadlineKey; }
	public String getStage() { return stage; }
	public void setStage(String stage) { this.stage = stage; }
	public String getRecipientKey() { return recipientKey; }
	public void setRecipientKey(String recipientKey) { this.recipientKey = recipientKey; }
	public Integer getRecipientLoginId() { return recipientLoginId; }
	public void setRecipientLoginId(Integer recipientLoginId) { this.recipientLoginId = recipientLoginId; }
	public String getRecipientName() { return recipientName; }
	public void setRecipientName(String recipientName) { this.recipientName = recipientName; }
	public String getRecipientEmail() { return recipientEmail; }
	public void setRecipientEmail(String recipientEmail) { this.recipientEmail = recipientEmail; }
	public String getChannel() { return channel; }
	public void setChannel(String channel) { this.channel = channel; }
	public String getDeliveryStatus() { return deliveryStatus; }
	public void setDeliveryStatus(String deliveryStatus) { this.deliveryStatus = deliveryStatus; }
	public String getMessage() { return message; }
	public void setMessage(String message) { this.message = message; }
	public int getAttempts() { return attempts; }
	public void setAttempts(int attempts) { this.attempts = attempts; }
	public String getLastError() { return lastError; }
	public void setLastError(String lastError) { this.lastError = lastError; }
	public LocalDateTime getLastAttemptAt() { return lastAttemptAt; }
	public void setLastAttemptAt(LocalDateTime lastAttemptAt) { this.lastAttemptAt = lastAttemptAt; }
	public LocalDateTime getRetryAt() { return retryAt; }
	public void setRetryAt(LocalDateTime retryAt) { this.retryAt = retryAt; }
	public LocalDateTime getDeliveredAt() { return deliveredAt; }
	public void setDeliveredAt(LocalDateTime deliveredAt) { this.deliveredAt = deliveredAt; }
	public String getPushReceiptId() { return pushReceiptId; }
	public void setPushReceiptId(String pushReceiptId) { this.pushReceiptId = pushReceiptId; }
	public LocalDateTime getCreatedAt() { return createdAt; }
	public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
	public LocalDateTime getUpdatedAt() { return updatedAt; }
	public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
