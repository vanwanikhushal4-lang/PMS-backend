package com.velox.itsm.api;

import java.util.Collections;
import java.util.List;

/**
 * Authenticated user claims extracted from or written to a mobile JWT.
 */
public final class MobileUserClaims {

	private final String username;
	private final String fullname;
	private final String role;
	private final String company;
	private final String companyCode;
	private final String designation;
	private final String branch;
	private final String department;
	private final String group;
	private final List<String> permissions;

	public MobileUserClaims(
			String username,
			String fullname,
			String role,
			String company,
			String companyCode,
			String designation,
			String branch,
			String department,
			List<String> permissions) {
		this(username, fullname, role, company, companyCode, designation, branch, department, "", permissions);
	}

	public MobileUserClaims(
			String username,
			String fullname,
			String role,
			String company,
			String companyCode,
			String designation,
			String branch,
			String department,
			String group,
			List<String> permissions) {
		this.username = username;
		this.fullname = fullname;
		this.role = role;
		this.company = company;
		this.companyCode = companyCode;
		this.designation = designation;
		this.branch = branch;
		this.department = department;
		this.group = group == null ? "" : group;
		this.permissions = permissions == null
				? Collections.emptyList()
				: Collections.unmodifiableList(permissions);
	}

	public String getUsername() {
		return username;
	}

	public String getFullname() {
		return fullname;
	}

	public String getRole() {
		return role;
	}

	public String getCompany() {
		return company;
	}

	public String getCompanyCode() {
		return companyCode;
	}

	public String getDesignation() {
		return designation;
	}

	public String getBranch() {
		return branch;
	}

	public String getDepartment() {
		return department;
	}

	public String getGroup() {
		return group;
	}

	public List<String> getPermissions() {
		return permissions;
	}
}
