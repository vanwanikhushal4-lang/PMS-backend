package com.velox.itsm.api;

public class MobileCreateProjectRequest {

	private String projectName;
	private String customerName;
	private String functionName;
	private String responsibility;
	private String productSuit;
	private String productTool;
	private String teamLeadId;
	private String projectManagerId;

	public String getProjectName() {
		return projectName;
	}

	public void setProjectName(String projectName) {
		this.projectName = projectName;
	}

	public String getCustomerName() {
		return customerName;
	}

	public void setCustomerName(String customerName) {
		this.customerName = customerName;
	}

	public String getFunctionName() {
		return functionName;
	}

	public void setFunctionName(String functionName) {
		this.functionName = functionName;
	}

	public String getResponsibility() {
		return responsibility;
	}

	public void setResponsibility(String responsibility) {
		this.responsibility = responsibility;
	}

	public String getProductSuit() {
		return productSuit;
	}

	public void setProductSuit(String productSuit) {
		this.productSuit = productSuit;
	}

	public String getProductTool() {
		return productTool;
	}

	public void setProductTool(String productTool) {
		this.productTool = productTool;
	}

	public String getTeamLeadId() { return teamLeadId; }
	public void setTeamLeadId(String teamLeadId) { this.teamLeadId = teamLeadId; }
	public String getProjectManagerId() { return projectManagerId; }
	public void setProjectManagerId(String projectManagerId) { this.projectManagerId = projectManagerId; }
}
