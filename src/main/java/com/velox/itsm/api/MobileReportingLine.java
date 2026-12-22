package com.velox.itsm.api;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.hibernate.Session;
import org.springframework.http.HttpStatus;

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

	/** Return true when the account is active and holds an MD / Managing Director role or designation. */
	static boolean isActiveMd(loginmaster account) {
		return isActive(account)
				&& (isMdTitle(account.getROLE_TYPE()) || isMdTitle(account.getDESIGNATION()));
	}

	private static boolean isMdTitle(String title) {
		if (title == null) {
			return false;
		}
		String normalized = title.toLowerCase(Locale.ROOT)
				.replaceAll("[\\s_.-]+", " ").trim();
		return "md".equals(normalized) || "managing director".equals(normalized);
	}

	private static boolean isManagedReportTitle(String title) {
		if (title == null) {
			return false;
		}
		String normalized = title.toLowerCase(Locale.ROOT)
				.replaceAll("[\\s_.-]+", " ").trim();
		switch (normalized) {
			case "md":
			case "managing director":
			case "project manager":
			case "head projects":
			case "team lead":
			case "team leader":
			case "teamlead":
			case "jr team lead":
			case "jr team leader":
			case "sr team lead":
			case "sr team leader":
				return true;
			default:
				return false;
		}
	}

	/** Use the current active account's role and designation for managed PMS reports. */
	static boolean canViewPmsReports(loginmaster account) {
		return isActive(account) && (isActiveAdmin(account) || isManagedReportTitle(account.getROLE_TYPE())
				|| isManagedReportTitle(account.getDESIGNATION()));
	}

	/**
	 * Validate and normalize a requested reporting manager reference (LOGINID or unique USERNAME)
	 * against active employees in the same company, preventing self-reporting and cycles.
	 * Returns null when rawRef is empty (clearing the reporting manager).
	 */
	static String resolveReportingManagerIdForSave(
			Session session, int employeeLoginId, String company, String rawRef) {
		String identifier = rawRef == null ? "" : rawRef.trim();
		if (identifier.isEmpty()) {
			return null;
		}
		String targetCompany = company == null ? "" : company.trim();
		if (targetCompany.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_reporting_manager",
					"Company is required to validate reporting manager");
		}
		List<loginmaster> directory = session.createQuery(
				"FROM loginmaster WHERE LOWER(COMPANY) = LOWER(:company)", loginmaster.class)
				.setParameter("company", targetCompany)
				.list();

		loginmaster matched = null;
		boolean ambiguous = false;
		for (loginmaster candidate : directory) {
			if (identifier.equals(Integer.toString(candidate.getLOGINID()))) {
				matched = candidate;
				ambiguous = false;
				break;
			}
			if (candidate.getUSERNAME() != null && identifier.equalsIgnoreCase(candidate.getUSERNAME().trim())) {
				ambiguous |= matched != null;
				matched = candidate;
			}
		}
		if (ambiguous) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_reporting_manager",
					"Reporting manager username is ambiguous; use numeric LOGINID");
		}
		if (matched == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_reporting_manager",
					"Reporting manager not found in company");
		}
		if (!isActive(matched)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_reporting_manager",
					"Reporting manager account must be active");
		}
		if (matched.getLOGINID() == employeeLoginId) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_reporting_manager",
					"A user cannot report to themselves");
		}

		// Prevent reporting cycles (e.g., A -> B -> A)
		Set<Integer> visited = new HashSet<>();
		visited.add(employeeLoginId);
		loginmaster cursor = matched;
		while (cursor != null && visited.add(cursor.getLOGINID())) {
			cursor = resolveManager(cursor, directory);
			if (cursor != null && cursor.getLOGINID() == employeeLoginId) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_reporting_manager",
						"Selected reporting manager would create a reporting cycle");
			}
		}
		return Integer.toString(matched.getLOGINID());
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
