package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.velox.itsm.api.MobileSecondReviewerResolver.DecisionSource;
import com.velox.itsm.api.MobileSecondReviewerResolver.Resolution;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.loginmaster;

class MobileSecondReviewerResolverTest {

	private static final Instant NOW = Instant.parse("2026-12-15T06:30:00Z");

	@Test
	void prefersEligibleReportingManagerOverProjectManager() {
		loginmaster assignee = employee(1, "dev", "Developer", "Alpha", "true", "4");
		loginmaster lead = employee(2, "lead", "Lead", "Alpha", "true", "3");
		loginmaster pm = employee(3, "pm", "Project Manager", "Alpha", "true", null);
		loginmaster reportingMgr = employee(4, "rm", "Reporting Manager", "Alpha", "true", null);
		MobileProjectApiState project = projectState(100, "Alpha", 3, 2);

		Resolution resolution = MobileSecondReviewerResolver.resolve(
				"Alpha", assignee, 1, 2, 100, project, List.of(assignee, lead, pm, reportingMgr), NOW);

		assertTrue(resolution.isResolved());
		assertEquals(4, resolution.managerId);
		assertEquals(DecisionSource.REPORTING_MANAGER, resolution.source);
		assertEquals(NOW.toString(), resolution.resolvedAt);
		assertNull(resolution.unresolvedReason);
	}

	@Test
	void fallsBackToProjectManagerWhenReportingManagerMatchesLeadOrIsUnavailable() {
		loginmaster lead = employee(2, "lead", "Lead", "Alpha", "true", "3");
		loginmaster pm = employee(3, "pm", "Project Manager", "Alpha", "true", null);
		loginmaster inactiveRm = employee(4, "rm_off", "Inactive RM", "Alpha", "false", null);
		loginmaster betaRm = employee(5, "rm_beta", "Beta RM", "Beta", "true", null);
		MobileProjectApiState project = projectState(100, "Alpha", 3, 2);

		// Case 1: Assignee reports directly to Team Lead (id=2)
		loginmaster devReportingToLead = employee(1, "dev", "Developer", "Alpha", "true", "2");
		Resolution leadOverlap = MobileSecondReviewerResolver.resolve(
				"Alpha", devReportingToLead, 1, 2, 100, project, List.of(devReportingToLead, lead, pm), NOW);
		assertTrue(leadOverlap.isResolved());
		assertEquals(3, leadOverlap.managerId);
		assertEquals(DecisionSource.PROJECT_MANAGER, leadOverlap.source);

		// Case 2: Reporting manager is inactive
		loginmaster devWithInactiveRm = employee(1, "dev", "Developer", "Alpha", "true", "4");
		Resolution inactiveFallback = MobileSecondReviewerResolver.resolve(
				"Alpha", devWithInactiveRm, 1, 2, 100, project, List.of(devWithInactiveRm, lead, pm, inactiveRm), NOW);
		assertTrue(inactiveFallback.isResolved());
		assertEquals(3, inactiveFallback.managerId);
		assertEquals(DecisionSource.PROJECT_MANAGER, inactiveFallback.source);

		// Case 3: Reporting manager is absent or in another company
		loginmaster devWithBetaRm = employee(1, "dev", "Developer", "Alpha", "true", "rm_beta");
		Resolution crossCompanyFallback = MobileSecondReviewerResolver.resolve(
				"Alpha", devWithBetaRm, 1, 2, 100, project, List.of(devWithBetaRm, lead, pm, betaRm), NOW);
		assertTrue(crossCompanyFallback.isResolved());
		assertEquals(3, crossCompanyFallback.managerId);
		assertEquals(DecisionSource.PROJECT_MANAGER, crossCompanyFallback.source);
	}

	@Test
	void returnsClearUnresolvedReasonWhenNoEligibleDistinctReviewerExists() {
		loginmaster dev = employee(1, "dev", "Developer", "Alpha", "true", "2");
		loginmaster lead = employee(2, "lead", "Lead", "Alpha", "true", null);
		loginmaster inactivePm = employee(3, "pm", "PM", "Alpha", "false", null);
		loginmaster betaPm = employee(4, "pm_beta", "Beta PM", "Beta", "true", null);

		// Inactive PM
		Resolution inactivePmRes = MobileSecondReviewerResolver.resolve(
				"Alpha", dev, 1, 2, 100, projectState(100, "Alpha", 3, 2), List.of(dev, lead, inactivePm), NOW);
		assertFalse(inactivePmRes.isResolved());
		assertNull(inactivePmRes.managerId);
		assertEquals(DecisionSource.UNRESOLVED, inactivePmRes.source);
		assertTrue(inactivePmRes.unresolvedReason.contains("Team Lead"));
		assertTrue(inactivePmRes.unresolvedReason.contains("inactive"));

		// PM overlaps Lead
		Resolution pmIsLeadRes = MobileSecondReviewerResolver.resolve(
				"Alpha", dev, 1, 2, 100, projectState(100, "Alpha", 2, 2), List.of(dev, lead), NOW);
		assertFalse(pmIsLeadRes.isResolved());
		assertTrue(pmIsLeadRes.unresolvedReason.contains("matches the Team Lead"));

		// PM in different company
		Resolution crossCompanyPmRes = MobileSecondReviewerResolver.resolve(
				"Alpha", dev, 1, 2, 100, projectState(100, "Alpha", 4, 2), List.of(dev, lead, betaPm), NOW);
		assertFalse(crossCompanyPmRes.isResolved());
		assertTrue(crossCompanyPmRes.unresolvedReason.contains("missing or outside the task company"));

		// Standalone task without project
		Resolution standaloneRes = MobileSecondReviewerResolver.resolve(
				"Alpha", dev, 1, 2, null, null, List.of(dev, lead), NOW);
		assertFalse(standaloneRes.isResolved());
		assertTrue(standaloneRes.unresolvedReason.contains("no linked project"));
	}

	private static loginmaster employee(
			int id, String username, String fullName, String company, String activeStatus, String reportingTo) {
		loginmaster emp = new loginmaster();
		emp.setLOGINID(id);
		emp.setUSERNAME(username);
		emp.setFULL_NAME(fullName);
		emp.setCOMPANY(company);
		emp.setACTIVE_STATUS(activeStatus);
		emp.setREPORTING_TO_MANAGER(reportingTo);
		return emp;
	}

	private static MobileProjectApiState projectState(int projectId, String company, int pmId, Integer leadId) {
		MobileProjectApiState state = new MobileProjectApiState();
		state.setProjectSrNo(projectId);
		state.setCompany(company);
		state.setProjectManagerLoginId(pmId);
		state.setTeamLeadLoginId(leadId);
		return state;
	}
}
