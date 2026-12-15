package com.velox.itsm.api;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.loginmaster;

/**
 * Resolves the second completion reviewer from verified employee and project records:
 * prefers the assignee's active, distinct Reporting Manager and falls back to the
 * task project's assigned active, distinct Project Manager when the reporting line
 * is absent, inactive, or overlaps the assignee or Team Lead.
 */
final class MobileSecondReviewerResolver {

	enum DecisionSource {
		REPORTING_MANAGER,
		PROJECT_MANAGER,
		EXPLICIT_REQUEST,
		OPERATOR_OVERRIDE,
		UNRESOLVED
	}

	static final class Resolution {
		final Integer managerId;
		final DecisionSource source;
		final String resolvedAt;
		final String unresolvedReason;

		private Resolution(Integer managerId, DecisionSource source, String resolvedAt, String unresolvedReason) {
			this.managerId = managerId;
			this.source = source;
			this.resolvedAt = resolvedAt;
			this.unresolvedReason = unresolvedReason;
		}

		static Resolution resolved(int managerId, DecisionSource source, String resolvedAt) {
			return new Resolution(managerId, source, resolvedAt, null);
		}

		static Resolution unresolved(String reason, String resolvedAt) {
			return new Resolution(null, DecisionSource.UNRESOLVED, resolvedAt, truncateReason(reason));
		}

		boolean isResolved() {
			return managerId != null;
		}
	}

	private MobileSecondReviewerResolver() {
	}

	static Resolution resolve(
			String company,
			loginmaster assignee,
			int assigneeId,
			int leadId,
			Integer projectId,
			MobileProjectApiState projectState,
			List<loginmaster> companyDirectory,
			Instant now) {
		String resolvedAt = (now == null ? Instant.now() : now).toString();
		String normalizedCompany = trimToNull(company);
		if (normalizedCompany == null || assigneeId <= 0 || leadId <= 0 || assigneeId == leadId) {
			return Resolution.unresolved("Task scope participants are invalid for reviewer resolution", resolvedAt);
		}
		List<loginmaster> directory = companyDirectory == null ? List.of() : companyDirectory;
		loginmaster resolvedAssignee = assignee != null ? assignee : findById(directory, assigneeId);
		if (resolvedAssignee == null || !sameCompany(resolvedAssignee.getCOMPANY(), normalizedCompany)) {
			return Resolution.unresolved("Assignee account is missing from the task company directory", resolvedAt);
		}

		loginmaster reportingManager = MobileReportingLine.resolveManager(resolvedAssignee, directory);
		if (isEligibleReviewerAccount(reportingManager, normalizedCompany, assigneeId, leadId)) {
			return Resolution.resolved(reportingManager.getLOGINID(), DecisionSource.REPORTING_MANAGER, resolvedAt);
		}
		String reportingGap = describeReportingManagerGap(
				resolvedAssignee, reportingManager, normalizedCompany, assigneeId, leadId, directory);

		if (projectId == null || projectId <= 0) {
			return Resolution.unresolved(reportingGap + "; task has no linked project for fallback", resolvedAt);
		}
		if (projectState == null || projectState.getProjectSrNo() != projectId) {
			return Resolution.unresolved(
					reportingGap + "; project staffing state is missing for project " + projectId, resolvedAt);
		}
		String projectCompany = trimToNull(projectState.getCompany());
		if (projectCompany == null || !normalizedCompany.equalsIgnoreCase(projectCompany)) {
			return Resolution.unresolved(
					reportingGap + "; project staffing company does not match task company", resolvedAt);
		}

		int pmId = projectState.getProjectManagerLoginId();
		if (pmId <= 0) {
			return Resolution.unresolved(reportingGap + "; project has no assigned Project Manager", resolvedAt);
		}
		loginmaster projectManager = findById(directory, pmId);
		if (isEligibleReviewerAccount(projectManager, normalizedCompany, assigneeId, leadId)) {
			return Resolution.resolved(projectManager.getLOGINID(), DecisionSource.PROJECT_MANAGER, resolvedAt);
		}
		String pmGap = describeProjectManagerGap(projectManager, pmId, normalizedCompany, assigneeId, leadId);
		return Resolution.unresolved(reportingGap + "; " + pmGap, resolvedAt);
	}

	static boolean isEligibleReviewerAccount(loginmaster candidate, String company, int assigneeId, int leadId) {
		return candidate != null
				&& candidate.getLOGINID() > 0
				&& candidate.getLOGINID() != assigneeId
				&& candidate.getLOGINID() != leadId
				&& sameCompany(candidate.getCOMPANY(), company)
				&& MobileReportingLine.isActive(candidate)
				&& trimToNull(candidate.getFULL_NAME()) != null;
	}

	private static String describeReportingManagerGap(
			loginmaster assignee,
			loginmaster resolvedManager,
			String company,
			int assigneeId,
			int leadId,
			List<loginmaster> directory) {
		if (resolvedManager != null) {
			if (resolvedManager.getLOGINID() == leadId) {
				return "Reporting Manager matches the project Team Lead";
			}
			if (resolvedManager.getLOGINID() == assigneeId) {
				return "Reporting Manager matches the assignee";
			}
			if (trimToNull(resolvedManager.getFULL_NAME()) == null) {
				return "Reporting Manager account is missing a display name";
			}
			return "Reporting Manager is ineligible";
		}

		String rawRef = trimToNull(assignee.getREPORTING_TO_MANAGER());
		if (rawRef == null) {
			return "Assignee has no Reporting Manager configured";
		}
		loginmaster rawMatch = findReportingCandidateInCompany(rawRef, company, directory);
		if (rawMatch == null) {
			return "Reporting Manager is missing or outside the task company";
		}
		if (rawMatch.getLOGINID() == assigneeId) {
			return "Reporting Manager cannot be the assignee";
		}
		if (!MobileReportingLine.isActive(rawMatch)) {
			return "Reporting Manager account is inactive";
		}
		return "Reporting Manager could not be resolved uniquely";
	}

	private static String describeProjectManagerGap(
			loginmaster projectManager, int pmId, String company, int assigneeId, int leadId) {
		if (projectManager == null || !sameCompany(projectManager.getCOMPANY(), company)) {
			return "project Project Manager (" + pmId + ") is missing or outside the task company";
		}
		if (projectManager.getLOGINID() == assigneeId) {
			return "project Project Manager cannot be the assignee";
		}
		if (projectManager.getLOGINID() == leadId) {
			return "project Project Manager matches the Team Lead";
		}
		if (!MobileReportingLine.isActive(projectManager)) {
			return "project Project Manager account is inactive";
		}
		if (trimToNull(projectManager.getFULL_NAME()) == null) {
			return "project Project Manager account is missing a display name";
		}
		return "project Project Manager is ineligible";
	}

	private static loginmaster findReportingCandidateInCompany(
			String identifier, String company, List<loginmaster> directory) {
		loginmaster usernameMatch = null;
		boolean ambiguous = false;
		for (loginmaster candidate : directory) {
			if (candidate == null || !sameCompany(candidate.getCOMPANY(), company)) {
				continue;
			}
			if (identifier.equals(Integer.toString(candidate.getLOGINID()))) {
				return candidate;
			}
			String username = trimToNull(candidate.getUSERNAME());
			if (username != null && identifier.equalsIgnoreCase(username)) {
				ambiguous |= usernameMatch != null;
				usernameMatch = candidate;
			}
		}
		return ambiguous ? null : usernameMatch;
	}

	private static loginmaster findById(List<loginmaster> directory, int loginId) {
		for (loginmaster candidate : directory) {
			if (candidate != null && candidate.getLOGINID() == loginId) {
				return candidate;
			}
		}
		return null;
	}

	private static boolean sameCompany(String candidateCompany, String targetCompany) {
		String left = trimToNull(candidateCompany);
		String right = trimToNull(targetCompany);
		return left != null && right != null && left.equalsIgnoreCase(right);
	}

	private static String trimToNull(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	private static String truncateReason(String reason) {
		String trimmed = trimToNull(reason);
		if (trimmed == null) {
			return "No eligible second reviewer found";
		}
		return trimmed.length() <= 255 ? trimmed : trimmed.substring(0, 255);
	}
}
