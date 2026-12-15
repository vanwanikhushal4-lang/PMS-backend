package com.velox.itsm.api;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.hibernate.LockMode;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.velox.itsm.api.MobileSecondReviewerResolver.DecisionSource;
import com.velox.itsm.api.MobileSecondReviewerResolver.Resolution;
import com.velox.itsm.api.MobileTaskCompletionService.Actor;
import com.velox.itsm.api.MobileTaskCompletionService.Scope;
import com.velox.itsm.api.MobileTaskCompletionService.Stage;
import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.TaskOverdueDelivery;
import com.velox.itsm.model.loginmaster;

/**
 * Reconciles existing open tasks missing a mobile_task_completion row,
 * enrolling only records whose company, assignee, and reviewer IDs verify cleanly.
 */
@Service
public class MobileTaskCompletionReconciliationService {

	private final SessionFactory sessionFactory;
	private final MobileTaskCompletionService completions;
	private final TransactionTemplate readTx;
	private final TransactionTemplate perTaskTx;

	public MobileTaskCompletionReconciliationService(SessionFactory sessionFactory,
			PlatformTransactionManager transactionManager,
			MobileTaskCompletionService completions) {
		this.sessionFactory = sessionFactory;
		this.completions = completions;
		this.readTx = new TransactionTemplate(transactionManager);
		this.readTx.setReadOnly(true);
		this.perTaskTx = new TransactionTemplate(transactionManager);
		this.perTaskTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	public Map<String, Object> reconcileOpenTasks(String targetCompany, boolean dryRun,
			Collection<Integer> excludeTaskIds, Collection<Integer> includeTaskIds) {
		if (!completions.isEnabled()) {
			throw new MobileApiException(HttpStatus.CONFLICT, "task_completion_disabled",
					"Task completion approval workflow is disabled");
		}
		String companyScope = trimToNull(targetCompany);
		Set<Integer> excluded = toIdSet(excludeTaskIds);
		Set<Integer> included = toIdSet(includeTaskIds);

		List<Integer> candidateIds = readTx.execute(status -> findCandidateTaskIds(included));
		if (candidateIds == null) {
			candidateIds = List.of();
		}

		List<Integer> enrolledTaskIds = new ArrayList<>();
		List<Integer> wouldEnrollTaskIds = new ArrayList<>();
		List<Integer> skippedLegacyTaskIds = new ArrayList<>();
		List<Map<String, Object>> unresolved = new ArrayList<>();
		int[] alreadyEnrolledCount = { 0 };

		Map<Integer, Scope> existingScopes = completions.scopes(candidateIds);
		for (Integer taskId : candidateIds) {
			if (taskId == null || taskId <= 0) {
				continue;
			}
			if (existingScopes.containsKey(taskId)) {
				if (companyScope == null || companyScope.equalsIgnoreCase(existingScopes.get(taskId).company)) {
					alreadyEnrolledCount[0]++;
				}
				continue;
			}
			if (excluded.contains(taskId)) {
				Boolean belongs = readTx.execute(status -> belongsToTargetCompany(
						sessionFactory.getCurrentSession().get(DaywiseTask.class, taskId), companyScope));
				if (Boolean.TRUE.equals(belongs)) {
					skippedLegacyTaskIds.add(taskId);
				}
				continue;
			}
			perTaskTx.execute(status -> {
				reconcileSingleTask(taskId, companyScope, dryRun,
						enrolledTaskIds, wouldEnrollTaskIds, unresolved, alreadyEnrolledCount);
				return null;
			});
		}

		Map<String, Object> report = new LinkedHashMap<>();
		report.put("dryRun", dryRun);
		report.put("enrolledCount", enrolledTaskIds.size());
		report.put("enrolledTaskIds", enrolledTaskIds);
		if (dryRun) {
			report.put("wouldEnrollCount", wouldEnrollTaskIds.size());
			report.put("wouldEnrollTaskIds", wouldEnrollTaskIds);
		}
		report.put("alreadyEnrolledCount", alreadyEnrolledCount[0]);
		report.put("skippedLegacyTaskIds", skippedLegacyTaskIds);
		report.put("unresolvedCount", unresolved.size());
		report.put("unresolved", unresolved);
		return report;
	}

	public Map<String, Object> repairEscalatedOpenTasks(
			String targetCompany, boolean dryRun, Collection<Integer> includeTaskIds, MobileUserClaims operatorClaims) {
		if (!completions.isEnabled()) {
			throw new MobileApiException(HttpStatus.CONFLICT, "task_completion_disabled",
					"Task completion approval workflow is disabled");
		}
		String companyScope = trimToNull(targetCompany);
		if (companyScope == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"Target company is required for completion reviewer repair");
		}
		Set<Integer> included = toIdSet(includeTaskIds);
		Actor operator = operatorClaims == null ? null : completions.actor(operatorClaims);
		Integer operatorId = operator == null ? null : operator.id;

		List<Integer> candidateIds = readTx.execute(status -> findCandidateTaskIds(included));
		if (candidateIds == null) {
			candidateIds = List.of();
		}

		List<Integer> repairedTaskIds = new ArrayList<>();
		List<Integer> wouldRepairTaskIds = new ArrayList<>();
		List<Integer> reusedTaskIds = new ArrayList<>();
		List<Map<String, Object>> items = new ArrayList<>();
		List<Map<String, Object>> unresolved = new ArrayList<>();
		int[] inspectedCount = { 0 };

		Map<Integer, Scope> existingScopes = completions.scopes(candidateIds);
		for (Integer taskId : candidateIds) {
			if (taskId == null || taskId <= 0 || !existingScopes.containsKey(taskId)) {
				continue;
			}
			Scope snapshotScope = existingScopes.get(taskId);
			if (!companyScope.equalsIgnoreCase(snapshotScope.company)) {
				continue;
			}
			perTaskTx.execute(status -> {
				repairSingleTask(taskId, companyScope, dryRun, operatorId, inspectedCount,
						repairedTaskIds, wouldRepairTaskIds, reusedTaskIds, items, unresolved);
				return null;
			});
		}

		Map<String, Object> report = new LinkedHashMap<>();
		report.put("dryRun", dryRun);
		report.put("company", companyScope);
		report.put("inspectedCount", inspectedCount[0]);
		report.put("repairedCount", repairedTaskIds.size());
		report.put("repairedTaskIds", repairedTaskIds);
		if (dryRun) {
			report.put("wouldRepairCount", wouldRepairTaskIds.size());
			report.put("wouldRepairTaskIds", wouldRepairTaskIds);
		}
		report.put("reusedCount", reusedTaskIds.size());
		report.put("reusedTaskIds", reusedTaskIds);
		report.put("unresolvedCount", unresolved.size());
		report.put("unresolved", unresolved);
		report.put("items", items);
		return report;
	}

	private void repairSingleTask(
			int taskId,
			String companyScope,
			boolean dryRun,
			Integer operatorId,
			int[] inspectedCount,
			List<Integer> repairedTaskIds,
			List<Integer> wouldRepairTaskIds,
			List<Integer> reusedTaskIds,
			List<Map<String, Object>> items,
			List<Map<String, Object>> unresolved) {
		Session session = sessionFactory.getCurrentSession();
		DaywiseTask task = session.get(DaywiseTask.class, taskId, LockMode.PESSIMISTIC_WRITE);
		if (task == null || !isOpenForEnrollment(task)) {
			return;
		}
		Scope locked = completions.scope(taskId, true);
		if (locked == null || locked.stage == Stage.COMPLETED || !companyScope.equalsIgnoreCase(locked.company)) {
			return;
		}
		String authoritativeEscalationAt = findAdminEscalationTimestamp(session, locked.company, taskId);
		if (!locked.adminEscalated && authoritativeEscalationAt == null) {
			return;
		}
		inspectedCount[0]++;

		// Reuse existing valid reviewer so repeated runs are idempotent and preserve in-flight selections
		if (completions.hasValidSecondReviewer(locked)) {
			if (!dryRun && !locked.adminEscalated && authoritativeEscalationAt != null) {
				completions.markAdminEscalated(taskId, authoritativeEscalationAt);
			}
			reusedTaskIds.add(taskId);
			return;
		}

		MobileTaskApiState apiState = session.get(MobileTaskApiState.class, taskId);
		MobileProjectApiState projectState = task.getPROJECT_ID() == null
				? null
				: session.get(MobileProjectApiState.class, task.getPROJECT_ID());
		String apiCompany = apiState == null ? null : trimToNull(apiState.getCompany());
		String projectCompany = projectState == null ? null : trimToNull(projectState.getCompany());
		if ((apiCompany != null && !locked.company.equalsIgnoreCase(apiCompany))
				|| (projectCompany != null && !locked.company.equalsIgnoreCase(projectCompany))) {
			String reason = "Conflicting company between completion scope and task/project state";
			if (!dryRun) {
				completions.recordUnresolvedRepair(
						locked, reason, Instant.now().toString(), authoritativeEscalationAt, operatorId);
			}
			Map<String, Object> entry = repairReportEntry(task, locked, null, DecisionSource.UNRESOLVED.name(), reason, "UNRESOLVED");
			unresolved.add(entry);
			items.add(entry);
			return;
		}

		List<loginmaster> directory = session.createQuery(
				"FROM loginmaster WHERE COMPANY = :company", loginmaster.class)
				.setParameter("company", locked.company)
				.list();
		Resolution resolution = MobileSecondReviewerResolver.resolve(
				locked.company,
				null,
				locked.assigneeId,
				locked.leadId,
				task.getPROJECT_ID(),
				projectState,
				directory,
				Instant.now());

		if (!resolution.isResolved()) {
			if (!dryRun) {
				completions.recordUnresolvedRepair(
						locked, resolution.unresolvedReason, resolution.resolvedAt, authoritativeEscalationAt, operatorId);
			}
			Map<String, Object> entry = repairReportEntry(
					task, locked, null, DecisionSource.UNRESOLVED.name(), resolution.unresolvedReason, "UNRESOLVED");
			unresolved.add(entry);
			items.add(entry);
			return;
		}

		if (dryRun) {
			wouldRepairTaskIds.add(taskId);
			items.add(repairReportEntry(
					task, locked, resolution.managerId, resolution.source.name(), null, "WOULD_REPAIR"));
			return;
		}

		completions.applyRepairedSecondReviewer(
				locked, resolution.managerId, resolution.source.name(), resolution.resolvedAt,
				authoritativeEscalationAt, operatorId);
		repairedTaskIds.add(taskId);
		items.add(repairReportEntry(
				task, locked, resolution.managerId, resolution.source.name(), null, "REPAIRED"));
	}

	private List<Integer> findCandidateTaskIds(Set<Integer> included) {
		Session session = sessionFactory.getCurrentSession();
		if (!included.isEmpty()) {
			return session.createQuery(
					"SELECT SR_NO FROM DaywiseTask WHERE SR_NO IN (:ids) ORDER BY SR_NO ASC", Integer.class)
					.setParameterList("ids", included)
					.list();
		}
		return session.createQuery(
				"SELECT SR_NO FROM DaywiseTask WHERE STATUS IS NOT NULL AND TRIM(STATUS) <> '' "
						+ "AND UPPER(TRIM(STATUS)) <> 'NA' "
						+ "AND LOWER(TRIM(STATUS)) NOT IN ('completed', 'closed', 'cancelled', 'canceled') "
						+ "ORDER BY SR_NO ASC",
				Integer.class).list();
	}

	private void reconcileSingleTask(int taskId, String companyScope, boolean dryRun,
			List<Integer> enrolledTaskIds, List<Integer> wouldEnrollTaskIds,
			List<Map<String, Object>> unresolved, int[] alreadyEnrolledCount) {
		Session session = sessionFactory.getCurrentSession();
		DaywiseTask task = session.get(DaywiseTask.class, taskId, LockMode.PESSIMISTIC_WRITE);
		if (task == null || !isOpenForEnrollment(task)) {
			return;
		}
		Scope existing = completions.scope(taskId, true);
		if (existing != null) {
			if (companyScope == null || companyScope.equalsIgnoreCase(existing.company)) {
				alreadyEnrolledCount[0]++;
			}
			return;
		}

		MobileTaskApiState apiState = session.get(MobileTaskApiState.class, taskId);
		ProjectData project = task.getPROJECT_ID() == null ? null : session.get(ProjectData.class, task.getPROJECT_ID());
		MobileProjectApiState projectState = project == null
				? null
				: session.get(MobileProjectApiState.class, project.getSR_NO());

		String apiCompany = apiState == null ? null : trimToNull(apiState.getCompany());
		String projectCompany = projectState == null ? null : trimToNull(projectState.getCompany());
		if (apiCompany != null && projectCompany != null && !apiCompany.equalsIgnoreCase(projectCompany)) {
			if (companyScope == null || companyScope.equalsIgnoreCase(apiCompany)
					|| companyScope.equalsIgnoreCase(projectCompany)) {
				unresolved.add(unresolvedEntry(task, "Conflicting company between MobileTaskApiState and MobileProjectApiState"));
			}
			return;
		}
		String verifiedCompany = apiCompany != null ? apiCompany : projectCompany;
		if (verifiedCompany == null) {
			if (companyScope == null || referencesEmployeeInCompany(session, task, companyScope)) {
				unresolved.add(unresolvedEntry(task,
						"Missing authoritative company on MobileTaskApiState and MobileProjectApiState"));
			}
			return;
		}
		if (companyScope != null && !verifiedCompany.equalsIgnoreCase(companyScope)) {
			return;
		}

		if (apiState == null || apiState.getAssigneeLoginId() == null) {
			unresolved.add(unresolvedEntry(task, "Missing authoritative assignee ID in MobileTaskApiState"));
			return;
		}

		List<loginmaster> directory = session.createQuery(
				"FROM loginmaster WHERE COMPANY = :company", loginmaster.class)
				.setParameter("company", verifiedCompany)
				.list();

		loginmaster assignee = findActiveById(directory, apiState.getAssigneeLoginId());
		if (assignee == null) {
			unresolved.add(unresolvedEntry(task, "Assignee account is missing or inactive in company directory"));
			return;
		}
		if (!matchesLegacyNameIfPresent(task.getDEVELOPER_NAME(), assignee.getFULL_NAME())) {
			unresolved.add(unresolvedEntry(task, "Task DEVELOPER_NAME does not match verified assignee account"));
			return;
		}

		if (projectState == null || projectState.getTeamLeadLoginId() == null) {
			unresolved.add(unresolvedEntry(task, "Missing authoritative Team Lead ID on MobileProjectApiState"));
			return;
		}
		loginmaster lead = findActiveById(directory, projectState.getTeamLeadLoginId());
		if (lead == null) {
			unresolved.add(unresolvedEntry(task, "Project Team Lead account is missing or inactive in company directory"));
			return;
		}
		if (!matchesLegacyNameIfPresent(task.getTEAM_LEADER(), lead.getFULL_NAME())) {
			unresolved.add(unresolvedEntry(task, "Task TEAM_LEADER does not match verified project Team Lead"));
			return;
		}
		if (lead.getLOGINID() == assignee.getLOGINID()) {
			unresolved.add(unresolvedEntry(task, "Team Lead cannot be the same employee as the assignee"));
			return;
		}

		Integer assignerId = null;
		if (apiState.getActorLoginId() > 0) {
			loginmaster assigner = findByIdWithName(directory, apiState.getActorLoginId());
			if (assigner == null) {
				unresolved.add(unresolvedEntry(task, "Assigner account is missing from company directory"));
				return;
			}
			if (!matchesLegacyNameIfPresent(task.getASSIGNBY(), assigner.getFULL_NAME())) {
				unresolved.add(unresolvedEntry(task, "Task ASSIGNBY does not match verified assigner account"));
				return;
			}
			assignerId = assigner.getLOGINID();
		}

		Resolution resolution = MobileSecondReviewerResolver.resolve(
				verifiedCompany,
				assignee,
				assignee.getLOGINID(),
				lead.getLOGINID(),
				project == null ? null : project.getSR_NO(),
				projectState,
				directory,
				Instant.now());

		String adminEscalatedAt = findAdminEscalationTimestamp(session, verifiedCompany, taskId);
		if (dryRun) {
			wouldEnrollTaskIds.add(taskId);
			return;
		}
		completions.enroll(
				taskId,
				verifiedCompany,
				assignee.getLOGINID(),
				lead.getLOGINID(),
				resolution.managerId,
				resolution.source.name(),
				resolution.resolvedAt,
				resolution.unresolvedReason,
				assignerId,
				adminEscalatedAt);
		enrolledTaskIds.add(taskId);
	}

	private boolean belongsToTargetCompany(DaywiseTask task, String companyScope) {
		if (task == null) {
			return false;
		}
		if (companyScope == null) {
			return true;
		}
		Session session = sessionFactory.getCurrentSession();
		MobileTaskApiState apiState = session.get(MobileTaskApiState.class, task.getSR_NO());
		if (apiState != null && apiState.getCompany() != null) {
			return companyScope.equalsIgnoreCase(apiState.getCompany().trim());
		}
		if (task.getPROJECT_ID() != null) {
			MobileProjectApiState projectState = session.get(MobileProjectApiState.class, task.getPROJECT_ID());
			if (projectState != null && projectState.getCompany() != null) {
				return companyScope.equalsIgnoreCase(projectState.getCompany().trim());
			}
		}
		return referencesEmployeeInCompany(session, task, companyScope);
	}

	private static boolean referencesEmployeeInCompany(Session session, DaywiseTask task, String company) {
		String dev = trimToNull(task.getDEVELOPER_NAME());
		String assigner = trimToNull(task.getASSIGNBY());
		if (dev == null && assigner == null) {
			return false;
		}
		Long count = session.createQuery(
				"SELECT COUNT(LOGINID) FROM loginmaster WHERE LOWER(COMPANY) = LOWER(:company)"
						+ " AND (LOWER(TRIM(FULL_NAME)) = LOWER(:dev) OR LOWER(TRIM(FULL_NAME)) = LOWER(:assigner))",
				Long.class)
				.setParameter("company", company)
				.setParameter("dev", dev == null ? "" : dev)
				.setParameter("assigner", assigner == null ? "" : assigner)
				.uniqueResult();
		return count != null && count > 0L;
	}

	private static String findAdminEscalationTimestamp(Session session, String company, int taskId) {
		List<TaskOverdueDelivery> rows = session.createQuery(
				"FROM TaskOverdueDelivery WHERE LOWER(company) = LOWER(:company) AND taskSrNo = :taskId"
						+ " AND stage IN ('MD', 'ADMIN') AND deliveryStatus = 'DELIVERED'"
						+ " ORDER BY createdAt ASC",
				TaskOverdueDelivery.class)
				.setParameter("company", company)
				.setParameter("taskId", taskId)
				.setMaxResults(1)
				.list();
		if (rows.isEmpty() || rows.get(0).getCreatedAt() == null) {
			return null;
		}
		return rows.get(0).getCreatedAt().atOffset(ZoneOffset.UTC).toString();
	}

	private static boolean isOpenForEnrollment(DaywiseTask task) {
		String status = task.getSTATUS() == null ? "" : task.getSTATUS().trim();
		if (status.isEmpty() || "NA".equalsIgnoreCase(status)) {
			return false;
		}
		String lower = status.toLowerCase(Locale.ROOT);
		return !"completed".equals(lower) && !"closed".equals(lower)
				&& !"cancelled".equals(lower) && !"canceled".equals(lower);
	}

	private static loginmaster findActiveById(List<loginmaster> directory, int loginId) {
		for (loginmaster employee : directory) {
			if (employee.getLOGINID() == loginId && MobileReportingLine.isActive(employee)
					&& trimToNull(employee.getFULL_NAME()) != null) {
				return employee;
			}
		}
		return null;
	}

	private static loginmaster findByIdWithName(List<loginmaster> directory, int loginId) {
		for (loginmaster employee : directory) {
			if (employee.getLOGINID() == loginId && trimToNull(employee.getFULL_NAME()) != null) {
				return employee;
			}
		}
		return null;
	}

	private static boolean matchesLegacyNameIfPresent(String legacyName, String directoryName) {
		String trimmedLegacy = trimToNull(legacyName);
		if (trimmedLegacy == null || "NA".equalsIgnoreCase(trimmedLegacy)) {
			return true;
		}
		String trimmedDirectory = trimToNull(directoryName);
		return trimmedDirectory != null && trimmedLegacy.equalsIgnoreCase(trimmedDirectory);
	}

	private static Map<String, Object> unresolvedEntry(DaywiseTask task, String reason) {
		Map<String, Object> item = new LinkedHashMap<>();
		item.put("taskId", task.getSR_NO());
		String key = trimToNull(task.getTask_ID());
		item.put("taskKey", key != null ? key : ("TASK-" + task.getSR_NO()));
		item.put("reason", reason);
		return item;
	}

	private static Map<String, Object> repairReportEntry(
			DaywiseTask task,
			Scope scope,
			Integer proposedReviewer,
			String decisionSource,
			String unresolvedReason,
			String action) {
		Map<String, Object> item = new LinkedHashMap<>();
		item.put("taskId", task.getSR_NO());
		String key = trimToNull(task.getTask_ID());
		item.put("taskKey", key != null ? key : ("TASK-" + task.getSR_NO()));
		item.put("currentStage", scope.stage.name());
		item.put("previousReviewer", scope.managerId);
		item.put("proposedReviewer", proposedReviewer);
		item.put("decisionSource", decisionSource);
		item.put("unresolvedReason", unresolvedReason);
		item.put("action", action);
		return item;
	}

	private static Set<Integer> toIdSet(Collection<Integer> ids) {
		if (ids == null || ids.isEmpty()) {
			return Collections.emptySet();
		}
		Set<Integer> result = new LinkedHashSet<>();
		for (Integer id : ids) {
			if (id != null && id > 0) {
				result.add(id);
			}
		}
		return result;
	}

	private static String trimToNull(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}
}
