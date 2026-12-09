package com.velox.itsm.api;

public class MobileCreateRequirementRequest {

	private String poNumber;
	private String productSuit;
	private String securityTool;
	private String productManager;
	private String functionName;
	private String designation;
	private String description;
	private String note;
	private String status;

	public String getPoNumber() {
		return poNumber;
	}

	public void setPoNumber(String poNumber) {
		this.poNumber = poNumber;
	}

	public String getProductSuit() {
		return productSuit;
	}

	public void setProductSuit(String productSuit) {
		this.productSuit = productSuit;
	}

	public String getSecurityTool() {
		return securityTool;
	}

	public void setSecurityTool(String securityTool) {
		this.securityTool = securityTool;
	}

	public String getProductManager() {
		return productManager;
	}

	public void setProductManager(String productManager) {
		this.productManager = productManager;
	}

	public String getFunctionName() {
		return functionName;
	}

	public void setFunctionName(String functionName) {
		this.functionName = functionName;
	}

	public String getDesignation() {
		return designation;
	}

	public void setDesignation(String designation) {
		this.designation = designation;
	}

	public String getDescription() {
		return description;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	public String getNote() {
		return note;
	}

	public void setNote(String note) {
		this.note = note;
	}

	public String getStatus() {
		return status;
	}

	public void setStatus(String status) {
		this.status = status;
	}
}
