package com.velox.itsm.api;

public class MobileCreateTaskRequest {

	private Integer projectId;
	private String assigneeId;
	private String dueAt;
	private String customer;
	private String productSuit;
	private String productTool;
	private String functionName;
	private String module;
	private String title;
	private String subModule;
	private String description;
	private String responsibility;
	private String priority;
	private String weightage;
	private String assignedTo;
	private String teamLeadId;
	private String teamLeader;
	private String managerId;
	private String manager;
	private String tester;
	private String startDate;
	private String endDate;
	private String remark;

	public Integer getProjectId() { return projectId; }
	public void setProjectId(Integer projectId) { this.projectId = projectId; }
	public String getAssigneeId() { return assigneeId; }
	public void setAssigneeId(String assigneeId) { this.assigneeId = assigneeId; }
	public String getDueAt() { return dueAt; }
	public void setDueAt(String dueAt) { this.dueAt = dueAt; }
	public String getCustomer() { return customer; }
	public void setCustomer(String customer) { this.customer = customer; }
	public String getProductSuit() { return productSuit; }
	public void setProductSuit(String productSuit) { this.productSuit = productSuit; }
	public String getProductTool() { return productTool; }
	public void setProductTool(String productTool) { this.productTool = productTool; }
	public String getFunctionName() { return functionName; }
	public void setFunctionName(String functionName) { this.functionName = functionName; }
	public String getModule() { return module; }
	public void setModule(String module) { this.module = module; }
	public String getTitle() { return title; }
	public void setTitle(String title) { this.title = title; }
	public String getSubModule() { return subModule; }
	public void setSubModule(String subModule) { this.subModule = subModule; }
	public String getDescription() { return description; }
	public void setDescription(String description) { this.description = description; }
	public String getResponsibility() { return responsibility; }
	public void setResponsibility(String responsibility) { this.responsibility = responsibility; }
	public String getPriority() { return priority; }
	public void setPriority(String priority) { this.priority = priority; }
	public String getWeightage() { return weightage; }
	public void setWeightage(String weightage) { this.weightage = weightage; }
	public String getAssignedTo() { return assignedTo; }
	public void setAssignedTo(String assignedTo) { this.assignedTo = assignedTo; }
	public String getTeamLeadId() { return teamLeadId; }
	public void setTeamLeadId(String teamLeadId) { this.teamLeadId = teamLeadId; }
	public String getTeamLeader() { return teamLeader; }
	public void setTeamLeader(String teamLeader) { this.teamLeader = teamLeader; }
	public String getManagerId() { return managerId; }
	public void setManagerId(String managerId) { this.managerId = managerId; }
	public String getManager() { return manager; }
	public void setManager(String manager) { this.manager = manager; }
	public String getTester() { return tester; }
	public void setTester(String tester) { this.tester = tester; }
	public String getStartDate() { return startDate; }
	public void setStartDate(String startDate) { this.startDate = startDate; }
	public String getEndDate() { return endDate; }
	public void setEndDate(String endDate) { this.endDate = endDate; }
	public String getRemark() { return remark; }
	public void setRemark(String remark) { this.remark = remark; }
}
