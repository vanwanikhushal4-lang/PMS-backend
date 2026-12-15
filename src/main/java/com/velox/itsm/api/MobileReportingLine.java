package com.velox.itsm.api;

import java.util.List;
import java.util.Locale;

import com.velox.itsm.model.loginmaster;

final class MobileReportingLine {
	private MobileReportingLine() {
	}

	static loginmaster resolveManager(loginmaster employee, List<loginmaster> companyDirectory) {
		String value = employee.getREPORTING_TO_MANAGER();
		if (value == null || value.trim().isEmpty()) return null;
		String identifier = value.trim();
		loginmaster usernameMatch = null;
		boolean ambiguousUsername = false;
		for (loginmaster candidate : companyDirectory) {
			if (!employee.getCOMPANY().equalsIgnoreCase(candidate.getCOMPANY())) continue;
			if (identifier.equals(Integer.toString(candidate.getLOGINID()))) {
				return isEligibleManager(employee, candidate) ? candidate : null;
			}
			if (candidate.getUSERNAME() != null && identifier.equalsIgnoreCase(candidate.getUSERNAME().trim())) {
				ambiguousUsername |= usernameMatch != null;
				usernameMatch = candidate;
			}
		}
		return !ambiguousUsername && usernameMatch != null && isEligibleManager(employee, usernameMatch)
				? usernameMatch : null;
	}

	static boolean isActive(loginmaster employee) {
		return employee != null && isActiveStatus(employee.getACTIVE_STATUS());
	}

	static boolean isActiveStatus(String value) {
		if (value == null) return false;
		switch (value.trim().toLowerCase(Locale.ROOT)) {
			case "true":
			case "active":
			case "yes":
			case "1":
				return true;
			default:
				return false;
		}
	}

	private static boolean isEligibleManager(loginmaster employee, loginmaster candidate) {
		return candidate.getLOGINID() != employee.getLOGINID() && isActive(candidate);
	}
}
