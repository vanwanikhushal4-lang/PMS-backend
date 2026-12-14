package com.velox.itsm.api;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.velox.itsm.model.loginmaster;

/**
 * Authoritatively resolves mobile capability tokens alongside legacy SIDEBAR_SCOPE permissions
 * for sign-in, token refresh, and /api/mobile/auth/me.
 */
@Service
@Transactional(readOnly = true)
public class MobileCapabilityService {

	static final String CAP_USERS_TEAM_READ = "users.team.read";
	static final String CAP_PROJECTS_TEAM_READ = "projects.team.read";
	static final String CAP_PROJECTS_STAFFING_MANAGE = "projects.staffing.manage";
	static final String CAP_TASKS_ASSIGNED_TO_ME = "tasks.assigned-to-me";

	private static final Set<String> MANAGED_CAPABILITIES = Set.of(
			CAP_USERS_TEAM_READ,
			CAP_PROJECTS_TEAM_READ,
			CAP_PROJECTS_STAFFING_MANAGE,
			CAP_TASKS_ASSIGNED_TO_ME,
			MobileTaskCompletionService.REVIEW_CAPABILITY);

	private final SessionFactory sessionFactory;
	private final MobileTaskCompletionService completions;
	private final boolean usersTeamEnabled;
	private final boolean projectsTeamEnabled;
	private final boolean staffingEnabled;

	public MobileCapabilityService(SessionFactory sessionFactory, MobileTaskCompletionService completions) {
		this(sessionFactory, completions, true, true, true);
	}

	@Autowired
	public MobileCapabilityService(
			SessionFactory sessionFactory,
			MobileTaskCompletionService completions,
			@Value("${scm.mobile.hierarchy.users-team-enabled:true}") boolean usersTeamEnabled,
			@Value("${scm.mobile.hierarchy.projects-team-enabled:true}") boolean projectsTeamEnabled,
			@Value("${scm.mobile.hierarchy.staffing-enabled:true}") boolean staffingEnabled) {
		this.sessionFactory = sessionFactory;
		this.completions = completions;
		this.usersTeamEnabled = usersTeamEnabled;
		this.projectsTeamEnabled = projectsTeamEnabled;
		this.staffingEnabled = staffingEnabled;
	}

	public List<String> resolvePermissions(MobileUserClaims claims) {
		if (claims == null) {
			return List.of();
		}
		List<String> basePermissions = completions != null
				? completions.permissions(claims)
				: new ArrayList<>(claims.getPermissions());

		LinkedHashSet<String> resolved = new LinkedHashSet<>();
		for (String token : basePermissions) {
			if (token == null) continue;
			String trimmed = token.trim();
			if (trimmed.isEmpty()) continue;
			// Preserve tasks.completion.review computed by completions; strip all other dynamic tokens
			if (MobileTaskCompletionService.REVIEW_CAPABILITY.equals(trimmed)
					|| !MANAGED_CAPABILITIES.contains(trimmed)) {
				resolved.add(trimmed);
			}
		}

		loginmaster actor = resolveActiveActor(claims);
		if (actor == null) {
			return new ArrayList<>(resolved);
		}

		// Regular employees and supervisors alike can view their incoming & completed assignments
		resolved.add(CAP_TASKS_ASSIGNED_TO_ME);

		if (usersTeamEnabled) {
			resolved.add(CAP_USERS_TEAM_READ);
		}
		if (staffingEnabled && canManageStaffing(actor)) {
			resolved.add(CAP_PROJECTS_STAFFING_MANAGE);
		}
		if (projectsTeamEnabled && canReadProjectTeam(actor, resolved)) {
			resolved.add(CAP_PROJECTS_TEAM_READ);
		}

		return new ArrayList<>(resolved);
	}

	private boolean canManageStaffing(loginmaster actor) {
		String role = trim(actor.getROLE_TYPE());
		if ("MD".equalsIgnoreCase(role)
				|| "Admin".equalsIgnoreCase(role)
				|| "Project Manager".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role)) {
			return true;
		}
		Long managedProjects = sessionFactory.getCurrentSession().createQuery(
				"SELECT COUNT(projectSrNo) FROM MobileProjectApiState "
						+ "WHERE LOWER(company) = LOWER(:company) AND projectManagerLoginId = :loginId",
				Long.class)
				.setParameter("company", trim(actor.getCOMPANY()))
				.setParameter("loginId", actor.getLOGINID())
				.uniqueResult();
		return managedProjects != null && managedProjects > 0L;
	}

	private boolean canReadProjectTeam(loginmaster actor, Set<String> permissions) {
		if (canManageStaffing(actor) || "Team Lead".equalsIgnoreCase(trim(actor.getROLE_TYPE()))) {
			return true;
		}
		for (String perm : permissions) {
			if ("PMS".equalsIgnoreCase(perm) || "Projects".equalsIgnoreCase(perm)) {
				return true;
			}
		}
		Session session = sessionFactory.getCurrentSession();
		Long ledProjects = session.createQuery(
				"SELECT COUNT(projectSrNo) FROM MobileProjectApiState "
						+ "WHERE LOWER(company) = LOWER(:company) AND teamLeadLoginId = :loginId",
				Long.class)
				.setParameter("company", trim(actor.getCOMPANY()))
				.setParameter("loginId", actor.getLOGINID())
				.uniqueResult();
		if (ledProjects != null && ledProjects > 0L) {
			return true;
		}
		Long assignedProjectTasks = session.createQuery(
				"SELECT COUNT(t.SR_NO) FROM DaywiseTask t, MobileTaskApiState s "
						+ "WHERE t.SR_NO = s.taskSrNo AND t.PROJECT_ID IS NOT NULL "
						+ "AND LOWER(s.company) = LOWER(:company) AND s.assigneeLoginId = :loginId",
				Long.class)
				.setParameter("company", trim(actor.getCOMPANY()))
				.setParameter("loginId", actor.getLOGINID())
				.uniqueResult();
		return assignedProjectTasks != null && assignedProjectTasks > 0L;
	}

	private loginmaster resolveActiveActor(MobileUserClaims claims) {
		String username = trim(claims.getUsername());
		String company = trim(claims.getCompany());
		if (username.isEmpty() || company.isEmpty()) {
			return null;
		}
		List<loginmaster> rows = sessionFactory.getCurrentSession().createQuery(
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
		return MobileReportingLine.isActive(account) ? account : null;
	}

	private static String trim(String value) {
		return value == null ? "" : value.trim();
	}

	static List<String> managedCapabilityNames() {
		return Arrays.asList(
				CAP_USERS_TEAM_READ,
				CAP_PROJECTS_TEAM_READ,
				CAP_PROJECTS_STAFFING_MANAGE,
				CAP_TASKS_ASSIGNED_TO_ME,
				MobileTaskCompletionService.REVIEW_CAPABILITY);
	}
}
