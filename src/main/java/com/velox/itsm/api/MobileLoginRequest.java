package com.velox.itsm.api;

import com.fasterxml.jackson.annotation.JsonAlias;

public class MobileLoginRequest {

	@JsonAlias({ "companycode" })
	private String companyCode;
	private String username;
	private String password;

	public String getCompanyCode() {
		return companyCode;
	}

	public void setCompanyCode(String companyCode) {
		this.companyCode = companyCode;
	}

	public String getUsername() {
		return username;
	}

	public void setUsername(String username) {
		this.username = username;
	}

	public String getPassword() {
		return password;
	}

	public void setPassword(String password) {
		this.password = password;
	}
}
