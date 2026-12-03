package com.velox.itsm.api;

public class MobileVerifyOtpRequest {

	private String challengeToken;
	private String otp;

	public String getChallengeToken() {
		return challengeToken;
	}

	public void setChallengeToken(String challengeToken) {
		this.challengeToken = challengeToken;
	}

	public String getOtp() {
		return otp;
	}

	public void setOtp(String otp) {
		this.otp = otp;
	}
}
