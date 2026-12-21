package com.velox.itsm.api;

import java.util.List;
import java.util.Locale;

import org.hibernate.Session;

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

	/** Resolve the single active LOGINMASTER account matching the caller's username and company. */
	static loginmaster resolveActiveAccount(Session session, MobileUserClaims claims) {
		if (session == null || claims == null) {
			return null;
		}
		String username = claims.getUsername() == null ? "" : claims.getUsername().trim();
		String company = claims.getCompany() == null ? "" : claims.getCompany().trim();
		if (username.isEmpty() || company.isEmpty()) {
			return null;
		}
		List<loginmaster> rows = session.createQuery(
				"FROM loginmaster WHERE LOWER(USERNAME) = LOWER(:username) "
						+ "AND LOWER(COMPANY) = LOWER(:company) ORDER BY LOGINID ASC",
				loginmaster.class)
				.setParameter("username", username)
				.setParameter("company", company)
				.setMaxResults(2)
				.list();
		if (rows.size() != 1) {
			return null;
		}
		loginmaster account = rows.get(0);
		return isActive(account) ? account : null;
	}

	/** Return true only when the account is active and holds the Admin role. */
	static boolean isActiveAdmin(loginmaster account) {
		return isActive(account)
				&& account.getROLE_TYPE() != null
				&& "Admin".equalsIgnoreCase(account.getROLE_TYPE().trim());
	}

	/** Return true when the role grants read access to company PMS task reports. */
	static boolean isReportViewerRole(String role) {
		if (role == null) {
			return false;
		}
		String normalized = role.trim().toLowerCase(Locale.ROOT)
				.replace('_', ' ')
				.replaceAll("\\s+", " ");
		switch (normalized) {
			case "admin":
			case "md":
			case "project manager":
			case "head projects":
			case "team lead":
			case "team leader":
			case "teamlead":
				return true;
			default:
				return false;
		}
	}

	/** Return true only when the account is active and holds an Admin, MD, Project Manager, or Team Lead role. */
	static boolean canViewPmsReports(loginmaster account) {
		return isActive(account) && isReportViewerRole(account.getROLE_TYPE());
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
