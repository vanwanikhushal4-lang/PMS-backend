package com.velox.itsm.api;

public class MobileCreateTicketRequest {

	private String subject;
	private String description;
	private String category;
	private String subCategory1;
	private String subCategory2;
	private String priority;
	private String severity;
	private String branch;
	private String department;

	public String getSubject() { return subject; }
	public void setSubject(String subject) { this.subject = subject; }
	public String getDescription() { return description; }
	public void setDescription(String description) { this.description = description; }
	public String getCategory() { return category; }
	public void setCategory(String category) { this.category = category; }
	public String getSubCategory1() { return subCategory1; }
	public void setSubCategory1(String subCategory1) { this.subCategory1 = subCategory1; }
	public String getSubCategory2() { return subCategory2; }
	public void setSubCategory2(String subCategory2) { this.subCategory2 = subCategory2; }
	public String getPriority() { return priority; }
	public void setPriority(String priority) { this.priority = priority; }
	public String getSeverity() { return severity; }
	public void setSeverity(String severity) { this.severity = severity; }
	public String getBranch() { return branch; }
	public void setBranch(String branch) { this.branch = branch; }
	public String getDepartment() { return department; }
	public void setDepartment(String department) { this.department = department; }
}
