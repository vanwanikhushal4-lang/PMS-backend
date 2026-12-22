package com.velox.itsm.api;

import java.util.List;

/**
 * Request payload for creating or updating a user account in LOGINMASTER via mobile admin APIs.
 */
public class MobileAdminUserRequest {

	private String username;
	private String firstName;
	private String lastName;
	private String fullName;
	private String password;
	private String confirmPassword;
	private String email;
	private String phone;
	private String company;
	private String branch;
	private String department;
	private String subDepartment;
	private String location;
	private String roleType;
	private String level;
	private String designation;
	private String visibility;
	private String vipLogin;
	private String gender;
	private String categoryWithCompany;
	private List<String> loginScope;
	private List<String> categories;
	private List<String> groups;
	private List<String> sidebarScopes;
	private String reportingManagerId;
	private String reportingToManager;

	public String getUsername() {
		return username;
	}

	public void setUsername(String username) {
		this.username = username;
	}

	public String getFirstName() {
		return firstName;
	}

	public void setFirstName(String firstName) {
		this.firstName = firstName;
	}

	public String getLastName() {
		return lastName;
	}

	public void setLastName(String lastName) {
		this.lastName = lastName;
	}

	public String getFullName() {
		return fullName;
	}

	public void setFullName(String fullName) {
		this.fullName = fullName;
	}

	public String getPassword() {
		return password;
	}

	public void setPassword(String password) {
		this.password = password;
	}

	public String getConfirmPassword() {
		return confirmPassword;
	}

	public void setConfirmPassword(String confirmPassword) {
		this.confirmPassword = confirmPassword;
	}

	public String getEmail() {
		return email;
	}

	public void setEmail(String email) {
		this.email = email;
	}

	public String getPhone() {
		return phone;
	}

	public void setPhone(String phone) {
		this.phone = phone;
	}

	public String getCompany() {
		return company;
	}

	public void setCompany(String company) {
		this.company = company;
	}

	public String getBranch() {
		return branch;
	}

	public void setBranch(String branch) {
		this.branch = branch;
	}

	public String getDepartment() {
		return department;
	}

	public void setDepartment(String department) {
		this.department = department;
	}

	public String getSubDepartment() {
		return subDepartment;
	}

	public void setSubDepartment(String subDepartment) {
		this.subDepartment = subDepartment;
	}

	public String getLocation() {
		return location;
	}

	public void setLocation(String location) {
		this.location = location;
	}

	public String getRoleType() {
		return roleType;
	}

	public void setRoleType(String roleType) {
		this.roleType = roleType;
	}

	public String getLevel() {
		return level;
	}

	public void setLevel(String level) {
		this.level = level;
	}

	public String getDesignation() {
		return designation;
	}

	public void setDesignation(String designation) {
		this.designation = designation;
	}

	public String getVisibility() {
		return visibility;
	}

	public void setVisibility(String visibility) {
		this.visibility = visibility;
	}

	public String getVipLogin() {
		return vipLogin;
	}

	public void setVipLogin(String vipLogin) {
		this.vipLogin = vipLogin;
	}

	public String getGender() {
		return gender;
	}

	public void setGender(String gender) {
		this.gender = gender;
	}

	public String getCategoryWithCompany() {
		return categoryWithCompany;
	}

	public void setCategoryWithCompany(String categoryWithCompany) {
		this.categoryWithCompany = categoryWithCompany;
	}

	public List<String> getLoginScope() {
		return loginScope;
	}

	public void setLoginScope(List<String> loginScope) {
		this.loginScope = loginScope;
	}

	public List<String> getCategories() {
		return categories;
	}

	public void setCategories(List<String> categories) {
		this.categories = categories;
	}

	public List<String> getGroups() {
		return groups;
	}

	public void setGroups(List<String> groups) {
		this.groups = groups;
	}

	public List<String> getSidebarScopes() {
		return sidebarScopes;
	}

	public void setSidebarScopes(List<String> sidebarScopes) {
		this.sidebarScopes = sidebarScopes;
	}

	public String getReportingManagerId() {
		return reportingManagerId;
	}

	public void setReportingManagerId(String reportingManagerId) {
		this.reportingManagerId = reportingManagerId;
	}

	public String getReportingToManager() {
		return reportingToManager;
	}

	public void setReportingToManager(String reportingToManager) {
		this.reportingToManager = reportingToManager;
	}
}
