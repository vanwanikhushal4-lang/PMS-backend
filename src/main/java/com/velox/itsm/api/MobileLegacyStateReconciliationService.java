package com.velox.itsm.api;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.hibernate.LockMode;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.loginmaster;

/**
 * Inventories and safely backfills legacy ProjectData and DaywiseTask rows missing
 * MOBILE_PROJECT_API_STATE / MOBILE_TASK_API_STATE or valid ISO-8601 offset deadlines.
 */
@Service
public class MobileLegacyStateReconciliationService {

	private final SessionFactory sessionFactory;
	private final TransactionTemplate readTx;
	private final TransactionTemplate perItemTx;

	public MobileLegacyStateReconciliationService(SessionFactory sessionFactory,
			PlatformTransactionManager transactionManager) {
		this.sessionFactory = sessionFactory;
		this.readTx = new TransactionTemplate(transactionManager);
		this.readTx.setReadOnly(true);
		this.perItemTx = new TransactionTemplate(transactionManager);
		this.perItemTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	public Map<String, Object> reconcileLegacyState(String targetCompany, boolean dryRun) {
		String companyScope = trimToNull(targetCompany);
		if (companyScope == null) {
			throw new IllegalArgumentException("targetCompany is required");
		}

		List<Integer> projectIds = readTx.execute(status -> sessionFactory.getCurrentSession()
				.createQuery("SELECT SR_NO FROM ProjectData ORDER BY SR_NO ASC", Integer.class)
				.list());
		List<Integer> taskIds = readTx.execute(status -> sessionFactory.getCurrentSession()
				.createQuery(
						"SELECT SR_NO FROM DaywiseTask WHERE STATUS IS NULL OR TRIM(STATUS) = '' "
								+ "OR LOWER(TRIM(STATUS)) NOT IN ('completed', 'closed', 'cancelled', 'canceled') "
								+ "ORDER BY SR_NO ASC",
						Integer.class)
				.list());

		List<Integer> backfilledProjectIds = new ArrayList<>();
		List<Integer> wouldBackfillProjectIds = new ArrayList<>();
		List<Map<String, Object>> unresolvedProjects = new ArrayList<>();
		int[] alreadyTrackedProjects = { 0 };

		if (projectIds != null) {
			for (Integer projectId : projectIds) {
				if (projectId == null || projectId <= 0) continue;
				perItemTx.execute(status -> {
					reconcileSingleProject(projectId, companyScope, dryRun,
							backfilledProjectIds, wouldBackfillProjectIds, unresolvedProjects, alreadyTrackedProjects);
					return null;
				});
			}
		}

		List<Integer> backfilledTaskIds = new ArrayList<>();
		List<Integer> wouldBackfillTaskIds = new ArrayList<>();
		List<Map<String, Object>> unresolvedTasks = new ArrayList<>();
		List<Map<String, Object>> ineligibleDeadlines = new ArrayList<>();
		int[] alreadyTrackedTasks = { 0 };

		if (taskIds != null) {
			for (Integer taskId : taskIds) {
				if (taskId == null || taskId <= 0) continue;
				perItemTx.execute(status -> {
					reconcileSingleTask(taskId, companyScope, dryRun,
							backfilledTaskIds, wouldBackfillTaskIds, unresolvedTasks,
							ineligibleDeadlines, alreadyTrackedTasks);
					return null;
				});
			}
		}

		Map<String, Object> report = new LinkedHashMap<>();
		report.put("dryRun", dryRun);
		report.put("company", companyScope);
		report.put("alreadyTrackedProjectCount", alreadyTrackedProjects[0]);
		report.put("backfilledProjectCount", backfilledProjectIds.size());
		report.put("backfilledProjectIds", backfilledProjectIds);
		if (dryRun) {
			report.put("wouldBackfillProjectCount", wouldBackfillProjectIds.size());
			report.put("wouldBackfillProjectIds", wouldBackfillProjectIds);
		}
		report.put("unresolvedProjectCount", unresolvedProjects.size());
		report.put("unresolvedProjects", unresolvedProjects);

		report.put("alreadyTrackedTaskCount", alreadyTrackedTasks[0]);
		report.put("backfilledTaskCount", backfilledTaskIds.size());
		report.put("backfilledTaskIds", backfilledTaskIds);
		if (dryRun) {
			report.put("wouldBackfillTaskCount", wouldBackfillTaskIds.size());
			report.put("wouldBackfillTaskIds", wouldBackfillTaskIds);
		}
		report.put("unresolvedTaskCount", unresolvedTasks.size());
		report.put("unresolvedTasks", unresolvedTasks);
		report.put("ineligibleDeadlineCount", ineligibleDeadlines.size());
		report.put("ineligibleDeadlines", ineligibleDeadlines);
		return report;
	}

	private void reconcileSingleProject(int projectId, String companyScope, boolean dryRun,
			List<Integer> backfilledProjectIds, List<Integer> wouldBackfillProjectIds,
			List<Map<String, Object>> unresolvedProjects, int[] alreadyTrackedProjects) {
		Session session = sessionFactory.getCurrentSession();
		ProjectData project = session.get(ProjectData.class, projectId, LockMode.PESSIMISTIC_WRITE);
		if (project == null) return;

		MobileProjectApiState existing = session.get(MobileProjectApiState.class, projectId, LockMode.PESSIMISTIC_READ);
		if (existing != null) {
			if (companyScope.equalsIgnoreCase(trimToEmpty(existing.getCompany()))) {
				alreadyTrackedProjects[0]++;
			}
			return;
		}

		List<loginmaster> directory = companyDirectory(session, companyScope);
		String submittedBy = trimToNull(project.getSUBMITTEDBY());
		String ownerCompany = uniqueCompanyForName(session, submittedBy);
		if (ownerCompany != null && !companyScope.equalsIgnoreCase(ownerCompany)) {
			return;
		}
		if (submittedBy != null && existsInOtherCompany(session, submittedBy, companyScope)) {
			unresolvedProjects.add(unresolvedProject(project,
					"Project SUBMITTEDBY matches employees across multiple companies"));
			return;
		}
		EmployeeMatch owner = resolveUniqueActiveEmployee(submittedBy, directory);
		if (owner.status != MatchStatus.UNIQUE) {
			String reason = owner.status == MatchStatus.AMBIGUOUS
					? "Project SUBMITTEDBY matches multiple active employees in the company"
					: "Project SUBMITTEDBY could not be resolved to an active employee in the company";
			unresolvedProjects.add(unresolvedProject(project, reason));
			return;
		}

		if (dryRun) {
			wouldBackfillProjectIds.add(projectId);
			return;
		}

		LocalDateTime now = LocalDateTime.now();
		MobileProjectApiState state = new MobileProjectApiState();
		state.setProjectSrNo(project.getSR_NO());
		state.setCompany(companyScope);
		state.setActorLoginId(owner.employee.getLOGINID());
		state.setProjectManagerLoginId(owner.employee.getLOGINID());
		state.setTeamLeadLoginId(null);
		state.setRevision(1L);
		state.setCreatedAt(now);
		state.setUpdatedAt(now);
		session.save(state);
		backfilledProjectIds.add(projectId);
	}

	private void reconcileSingleTask(int taskId, String companyScope, boolean dryRun,
			List<Integer> backfilledTaskIds, List<Integer> wouldBackfillTaskIds,
			List<Map<String, Object>> unresolvedTasks, List<Map<String, Object>> ineligibleDeadlines,
			int[] alreadyTrackedTasks) {
		Session session = sessionFactory.getCurrentSession();
		DaywiseTask task = session.get(DaywiseTask.class, taskId, LockMode.PESSIMISTIC_WRITE);
		if (task == null || isClosed(task)) return;

		MobileTaskApiState existing = session.get(MobileTaskApiState.class, taskId, LockMode.PESSIMISTIC_READ);
		MobileProjectApiState projectState = task.getPROJECT_ID() == null
				? null
				: session.get(MobileProjectApiState.class, task.getPROJECT_ID());

		String taskCompany = existing != null ? trimToNull(existing.getCompany())
				: (projectState != null ? trimToNull(projectState.getCompany()) : null);
		if (taskCompany != null && !companyScope.equalsIgnoreCase(taskCompany)) {
			return;
		}
		if (taskCompany == null) {
			String devCompany = uniqueCompanyForName(session, task.getDEVELOPER_NAME());
			String assignerCompany = uniqueCompanyForName(session, task.getASSIGNBY());
			if ((devCompany != null && !companyScope.equalsIgnoreCase(devCompany))
					|| (assignerCompany != null && !companyScope.equalsIgnoreCase(assignerCompany))) {
				return;
			}
			if (existsInOtherCompany(session, task.getDEVELOPER_NAME(), companyScope)
					|| existsInOtherCompany(session, task.getASSIGNBY(), companyScope)) {
				unresolvedTasks.add(unresolvedTask(task,
						"Task employee names match accounts across multiple companies"));
				recordDeadlineEligibility(task, ineligibleDeadlines);
				return;
			}
		}

		if (existing != null) {
			alreadyTrackedTasks[0]++;
			recordDeadlineEligibility(task, ineligibleDeadlines);
			return;
		}

		if (task.getPROJECT_ID() != null && projectState == null) {
			unresolvedTasks.add(unresolvedTask(task,
					"Task links to PROJECT_ID " + task.getPROJECT_ID() + " which lacks MOBILE_PROJECT_API_STATE"));
			recordDeadlineEligibility(task, ineligibleDeadlines);
			return;
		}

		List<loginmaster> directory = companyDirectory(session, companyScope);
		EmployeeMatch assignee = resolveUniqueActiveEmployee(task.getDEVELOPER_NAME(), directory);
		if (assignee.status != MatchStatus.UNIQUE) {
			String reason = assignee.status == MatchStatus.AMBIGUOUS
					? "Task DEVELOPER_NAME matches multiple active employees in the company"
					: "Task DEVELOPER_NAME could not be resolved to an active employee in the company";
			unresolvedTasks.add(unresolvedTask(task, reason));
			recordDeadlineEligibility(task, ineligibleDeadlines);
			return;
		}

		int actorLoginId = 0;
		String assignBy = trimToNull(task.getASSIGNBY());
		if (assignBy != null && !"NA".equalsIgnoreCase(assignBy)) {
			EmployeeMatch assigner = resolveUniqueEmployeeAnyStatus(assignBy, directory);
			if (assigner.status == MatchStatus.AMBIGUOUS) {
				unresolvedTasks.add(unresolvedTask(task,
						"Task ASSIGNBY matches multiple employees in the company"));
				recordDeadlineEligibility(task, ineligibleDeadlines);
				return;
			}
			if (assigner.status == MatchStatus.MISSING) {
				unresolvedTasks.add(unresolvedTask(task,
						"Task ASSIGNBY could not be resolved in the company directory"));
				recordDeadlineEligibility(task, ineligibleDeadlines);
				return;
			}
			actorLoginId = assigner.employee.getLOGINID();
		}

		if (dryRun) {
			wouldBackfillTaskIds.add(taskId);
			recordDeadlineEligibility(task, ineligibleDeadlines);
			return;
		}

		LocalDateTime now = LocalDateTime.now();
		MobileTaskApiState state = new MobileTaskApiState();
		state.setTaskSrNo(task.getSR_NO());
		state.setCompany(companyScope);
		state.setActorLoginId(actorLoginId);
		state.setAssigneeLoginId(assignee.employee.getLOGINID());
		state.setRevision(1L);
		state.setCreatedAt(now);
		state.setUpdatedAt(now);
		session.save(state);
		backfilledTaskIds.add(taskId);
		recordDeadlineEligibility(task, ineligibleDeadlines);
	}

	private static void recordDeadlineEligibility(DaywiseTask task, List<Map<String, Object>> ineligibleDeadlines) {
		if (MobileOverdueNotificationService.parseDeadline(task.getEND_DATE()) != null) {
			return;
		}
		Map<String, Object> entry = new LinkedHashMap<>();
		entry.put("taskId", task.getSR_NO());
		entry.put("taskKey", resolvedTaskKey(task));
		entry.put("projectId", task.getPROJECT_ID());
		entry.put("endDate", trimToEmpty(task.getEND_DATE()));
		entry.put("reason", trimToNull(task.getEND_DATE()) == null
				? "Missing deadline"
				: "Deadline is not an ISO-8601 timestamp with UTC offset");
		ineligibleDeadlines.add(entry);
	}

	private static List<loginmaster> companyDirectory(Session session, String company) {
		return session.createQuery(
				"FROM loginmaster WHERE LOWER(COMPANY) = LOWER(:company) ORDER BY LOGINID ASC",
				loginmaster.class)
				.setParameter("company", company)
				.list();
	}

	private static String uniqueCompanyForName(Session session, String rawName) {
		String name = trimToNull(rawName);
		if (name == null || "NA".equalsIgnoreCase(name)) return null;
		List<loginmaster> matches = session.createQuery(
				"FROM loginmaster WHERE LOWER(TRIM(FULL_NAME)) = LOWER(:name)",
				loginmaster.class)
				.setParameter("name", name)
				.setMaxResults(2)
				.list();
		return matches.size() == 1 ? trimToNull(matches.get(0).getCOMPANY()) : null;
	}

	private static boolean existsInOtherCompany(Session session, String rawName, String companyScope) {
		String name = trimToNull(rawName);
		if (name == null || "NA".equalsIgnoreCase(name)) return false;
		Long count = session.createQuery(
				"SELECT COUNT(LOGINID) FROM loginmaster WHERE LOWER(TRIM(FULL_NAME)) = LOWER(:name) "
						+ "AND LOWER(COMPANY) <> LOWER(:company)",
				Long.class)
				.setParameter("name", name)
				.setParameter("company", companyScope)
				.uniqueResult();
		return count != null && count > 0L;
	}

	private static EmployeeMatch resolveUniqueActiveEmployee(String rawName, List<loginmaster> directory) {
		String target = trimToNull(rawName);
		if (target == null || "NA".equalsIgnoreCase(target)) {
			return EmployeeMatch.missing();
		}
		loginmaster match = null;
		for (loginmaster employee : directory) {
			if (!MobileReportingLine.isActive(employee)) continue;
			if (target.equalsIgnoreCase(trimToEmpty(employee.getFULL_NAME()))) {
				if (match != null) return EmployeeMatch.ambiguous();
				match = employee;
			}
		}
		return match == null ? EmployeeMatch.missing() : EmployeeMatch.unique(match);
	}

	private static EmployeeMatch resolveUniqueEmployeeAnyStatus(String rawName, List<loginmaster> directory) {
		String target = trimToNull(rawName);
		if (target == null || "NA".equalsIgnoreCase(target)) {
			return EmployeeMatch.missing();
		}
		loginmaster match = null;
		for (loginmaster employee : directory) {
			if (target.equalsIgnoreCase(trimToEmpty(employee.getFULL_NAME()))) {
				if (match != null) return EmployeeMatch.ambiguous();
				match = employee;
			}
		}
		return match == null ? EmployeeMatch.missing() : EmployeeMatch.unique(match);
	}

	private static boolean isClosed(DaywiseTask task) {
		String lower = trimToEmpty(task.getSTATUS()).toLowerCase(Locale.ROOT);
		return "completed".equals(lower) || "closed".equals(lower)
				|| "cancelled".equals(lower) || "canceled".equals(lower);
	}

	private static Map<String, Object> unresolvedProject(ProjectData project, String reason) {
		Map<String, Object> item = new LinkedHashMap<>();
		item.put("projectId", project.getSR_NO());
		item.put("projectName", trimToEmpty(project.getPROJECTNAME()));
		item.put("reason", reason);
		return item;
	}

	private static Map<String, Object> unresolvedTask(DaywiseTask task, String reason) {
		Map<String, Object> item = new LinkedHashMap<>();
		item.put("taskId", task.getSR_NO());
		item.put("taskKey", resolvedTaskKey(task));
		item.put("projectId", task.getPROJECT_ID());
		item.put("reason", reason);
		return item;
	}

	private static String resolvedTaskKey(DaywiseTask task) {
		String key = trimToNull(task.getTask_ID());
		return key != null ? key : ("TASK-" + task.getSR_NO());
	}

	private static String trimToEmpty(String value) {
		return value == null ? "" : value.trim();
	}

	private static String trimToNull(String value) {
		if (value == null) return null;
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	private enum MatchStatus { UNIQUE, MISSING, AMBIGUOUS }

	private static final class EmployeeMatch {
		final MatchStatus status;
		final loginmaster employee;

		private EmployeeMatch(MatchStatus status, loginmaster employee) {
			this.status = status;
			this.employee = employee;
		}

		static EmployeeMatch unique(loginmaster employee) { return new EmployeeMatch(MatchStatus.UNIQUE, employee); }
		static EmployeeMatch missing() { return new EmployeeMatch(MatchStatus.MISSING, null); }
		static EmployeeMatch ambiguous() { return new EmployeeMatch(MatchStatus.AMBIGUOUS, null); }
	}
}
