package com.velox.itsm.api;

import static com.velox.itsm.api.MobileAdminSupport.deletedId;
import static com.velox.itsm.api.MobileAdminSupport.nextId;
import static com.velox.itsm.api.MobileAdminSupport.optField;
import static com.velox.itsm.api.MobileAdminSupport.reqField;
import static com.velox.itsm.api.MobileAdminSupport.requireEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.format.DateTimeFormatter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.hibernate.LockMode;
import org.hibernate.Query;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.velox.itsm.api.MobileHierarchyResolver.DirectoryGraph;
import com.velox.itsm.api.MobileHierarchyResolver.HierarchyPage;
import com.velox.itsm.api.MobileHierarchyResolver.ScopeResult;
import com.velox.itsm.api.MobileOpaqueCursor.CursorBinding;
import com.velox.itsm.api.MobileTaskCompletionService.Actor;
import com.velox.itsm.api.MobileTaskCompletionService.Scope;
import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.MainTaskDetails;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.MobileProjectStaffingEvent;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.ProjectNameMaster;
import com.velox.itsm.model.ReviseDateHistory;
import com.velox.itsm.model.TEAM_MASTER;
import com.velox.itsm.model.TaskOverdueDelivery;
import com.velox.itsm.model.Update_Todays_Progress;
import com.velox.itsm.model.loginmaster;

/**
 * Queries and updates existing SCM project/task tables for mobile REST endpoints.
 */
@Service
@Transactional
public class MobilePmsService {

	private static final DateTimeFormatter TASK_UPDATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
	private static final DateTimeFormatter PROGRESS_DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");
	private static final DateTimeFormatter ASSIGN_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

	private final SessionFactory sessionFactory;
	private final MobileTaskCompletionService completions;
	private final MobileHierarchyResolver hierarchyResolver;
	private final MobileOpaqueCursor opaqueCursor;

	public MobilePmsService(SessionFactory sessionFactory, MobileTaskCompletionService completions) {
		this(sessionFactory, completions, new MobileHierarchyResolver(), new MobileOpaqueCursor());
	}

	@Autowired
	public MobilePmsService(
			SessionFactory sessionFactory,
			MobileTaskCompletionService completions,
			MobileHierarchyResolver hierarchyResolver,
			MobileOpaqueCursor opaqueCursor) {
		this.sessionFactory = sessionFactory;
		this.completions = completions;
		this.hierarchyResolver = hierarchyResolver;
		this.opaqueCursor = opaqueCursor;
	}

	@Transactional(readOnly = true)
	public List<Map<String, Object>> getAssignedToMe(MobileUserClaims user) {
		return getPersonalTasks(user, false,
				"(t.STATUS IS NULL OR LOWER(t.STATUS) NOT IN ('completed','cancelled','canceled'))");
	}

	@Transactional(readOnly = true)
	public List<Map<String, Object>> getAssignedByMe(MobileUserClaims user) {
		return getPersonalTasks(user, true, "1 = 1");
	}

	@Transactional(readOnly = true)
	public List<Map<String, Object>> getCompletedTasks(MobileUserClaims user) {
		return getPersonalTasks(user, false, "LOWER(t.STATUS) = 'completed'");
	}

	private List<Map<String, Object>> getPersonalTasks(MobileUserClaims user, boolean assignedBy, String status) {
		loginmaster actor = requireActorAccount(user);
		String stateField = assignedBy ? "actorLoginId" : "assigneeLoginId";
		String legacyField = assignedBy ? "ASSIGNBY" : "DEVELOPER_NAME";
		List<Integer> enrolledTaskIds = completions.taskIdsForParticipant(completions.actor(user), assignedBy);
		org.hibernate.query.Query<DaywiseTask> query = currentSession().createQuery(
				"FROM DaywiseTask t WHERE " + status + " AND ("
						+ "EXISTS (SELECT 1 FROM MobileTaskApiState s WHERE s.taskSrNo = t.SR_NO"
						+ " AND s.company = :company AND s." + stateField + " = :actorId)"
						+ (enrolledTaskIds.isEmpty() ? "" : " OR t.SR_NO IN (:enrolledTaskIds)")
						+ " OR (t." + legacyField + " = :name AND NOT EXISTS (SELECT 1 FROM MobileTaskApiState s"
						+ " WHERE s.taskSrNo = t.SR_NO))) ORDER BY t.SR_NO DESC", DaywiseTask.class)
				.setParameter("company", actor.getCOMPANY())
				.setParameter("actorId", actor.getLOGINID())
				.setParameter("name", actor.getFULL_NAME());
		if (!enrolledTaskIds.isEmpty()) {
			query.setParameterList("enrolledTaskIds", enrolledTaskIds);
		}
		List<DaywiseTask> rows = query.list();
		boolean uniqueName = Integer.valueOf(actor.getLOGINID()).equals(
				uniqueLoginIdForFullName(actor.getFULL_NAME(), actor.getCOMPANY()));
		Map<Integer, Scope> scopes = completionScopes(rows);
		rows.removeIf(task -> {
			Scope completionScope = scopes.get(task.getSR_NO());
			if (completionScope != null) {
				if (!actor.getCOMPANY().equalsIgnoreCase(completionScope.company)) {
					return true;
				}
				return assignedBy
						? !Integer.valueOf(actor.getLOGINID()).equals(completionScope.assignerId)
						: completionScope.assigneeId != actor.getLOGINID();
			}
			return !taskBelongsToCompany(task, user)
					|| (!uniqueName && currentSession().get(MobileTaskApiState.class, task.getSR_NO()) == null);
		});
		return toTaskMaps(rows, user);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getTaskDetail(int taskId, MobileUserClaims user) {
		DaywiseTask task = checkTaskAccess(currentSession().get(DaywiseTask.class, taskId), user, true, false);
		Scope scope = completions.scope(taskId, false);
		Map<String, Object> detail = taskWithCompletion(
				task, scope, scope == null ? null : completions.actor(user), user);
		String taskKey = resolvedTaskKey(task);
		if (scope != null && !hasUniqueWorkLogKey(task, taskKey)) {
			detail.put("workLog", false);
			detail.put("workLogs", List.of());
			return detail;
		}

		Query logQuery = currentSession().createQuery(
				"FROM Update_Todays_Progress WHERE TASK_ID = :taskId"
						+ (scope == null ? "" : " AND TASK_TYPE = 'General'") + " ORDER BY SR_NO DESC");
		logQuery.setParameter("taskId", taskKey);
		logQuery.setMaxResults(30);
		List<Update_Todays_Progress> logs = logQuery.list();

		List<Map<String, Object>> workLogs = new ArrayList<>(logs.size());
		for (Update_Todays_Progress log : logs) {
			workLogs.add(toWorkLogMap(log));
		}
		detail.put("workLogs", workLogs);
		return detail;
	}

	private boolean hasUniqueWorkLogKey(DaywiseTask task, String taskKey) {
		Long matches = currentSession().createQuery(
				"SELECT COUNT(SR_NO) FROM DaywiseTask WHERE SR_NO <> :id AND LOWER(TRIM(Task_ID)) = LOWER(:key)", Long.class)
				.setParameter("id", task.getSR_NO()).setParameter("key", taskKey).uniqueResult();
		return matches != null && matches == 0L;
	}

	public Map<String, Object> addWorkLog(int taskId, String note, MobileUserClaims user) {
		return addWorkLog(taskId, note, user, null);
	}

	public Map<String, Object> addWorkLog(int taskId, String note, MobileUserClaims user, Long expectedRevision) {
		String trimmedNote = note == null ? "" : note.trim();
		if (trimmedNote.isEmpty() || trimmedNote.length() > 255) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"note is required and must be at most 255 characters");
		}
		DaywiseTask task = requireTaskForUpdate(taskId, user, expectedRevision);
		Scope scope = completions.scope(taskId, true);
		if (scope != null) {
			if (!scope.canWriteProgress(completions.actor(user)) || MobileTaskCompletionService.isClosed(task)) {
				throw MobileTaskCompletionService.forbidden();
			}
			if (!hasUniqueWorkLogKey(task, resolvedTaskKey(task))) {
				throw MobileTaskCompletionService.conflict("This task's work log key must be reconciled before recording progress");
			}
		} else if (!isTaskAssignee(task, user) && !canManageTask(task, user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only the assignee or a task manager can log progress");
		}
		String today = LocalDateTime.now().format(PROGRESS_DATE_FORMAT);

		Update_Todays_Progress log = buildProgressEntry(
				task, requireFullname(user), today, trimmedNote, nonEmptyOrDefault(task.getSTATUS(), "In Progress"));
		currentSession().save(log);
		bumpTaskRevision(task, user, null);
		Map<String, Object> response = toWorkLogMap(log);
		response.put("revision", currentTaskRevision(task));
		return response;
	}

	public Map<String, Object> completeTask(int taskId, MobileUserClaims user) {
		return completeTask(taskId, user, null);
	}

	public Map<String, Object> completeTask(int taskId, MobileUserClaims user, Long expectedRevision) {
		DaywiseTask task = requireTaskForUpdate(taskId, user, expectedRevision);
		requireLegacyTask(taskId, "Submit this task for completion approval");
		String fullname = requireFullname(user);
		if (!hasCompanyWideProjectAccess(user.getRole()) && !isTaskAssignee(task, user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only the assigned developer can complete this task");
		}
		if ("Completed".equalsIgnoreCase(task.getSTATUS())) {
			return toTaskMap(task);
		}
		if (isClosed(task)) {
			throw new MobileApiException(HttpStatus.CONFLICT, "task_closed", "This task is already closed");
		}

		closeTask(task, fullname, user);
		return toTaskMap(task);
	}

	public Map<String, Object> advanceCompletion(int taskId, String revision, String requestKey,
			String action, String note, MobileUserClaims user) {
		DaywiseTask task = requireAuthorizedTask(taskId, user, true);
		Scope scope = completions.scope(taskId, true);
		if (scope == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "not_found", "Task is not enrolled for completion approval");
		}
		Actor actor = completions.actor(user);
		return Map.of("completion", completions.transition(scope, task, actor, revision, requestKey, action, note,
				() -> closeTask(task, actor.name, user)));
	}

	public Map<String, Object> designateCompletionReviewer(
			int taskId, Integer reviewerId, String reason, MobileUserClaims user) {
		DaywiseTask task = currentSession().get(DaywiseTask.class, taskId, LockMode.PESSIMISTIC_WRITE);
		if (task == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "task_not_found", "Task not found");
		}
		if (!taskBelongsToCompany(task, user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Task is outside the authenticated company scope");
		}
		Scope scope = completions.scope(taskId, true);
		if (scope == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "not_found", "Task is not enrolled for completion approval");
		}
		if (reviewerId == null || reviewerId <= 0) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"A valid reviewerId or managerId is required");
		}
		Actor operator = completions.actor(user);
		return Map.of("completion", completions.designateSecondReviewer(scope, task, operator, reviewerId, reason));
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getCompletionReviews(MobileUserClaims user, String after) {
		Actor actor = completions.actor(user);
		List<Scope> page = completions.reviewPage(actor, after);
		int limit = Math.min(page.size(), MobileTaskCompletionService.PAGE_SIZE);
		List<Map<String, Object>> items = new ArrayList<>(limit);
		for (Scope scope : page.subList(0, limit)) {
			DaywiseTask task = currentSession().get(DaywiseTask.class, scope.taskId);
			if (task != null) {
				items.add(taskWithCompletion(task, scope, actor, user));
			}
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("items", items);
		result.put("nextCursor", page.size() > limit ? String.valueOf(page.get(limit - 1).taskId) : null);
		return result;
	}

	private void closeTask(DaywiseTask task, String fullname, MobileUserClaims user) {
		LocalDateTime now = LocalDateTime.now();
		task.setSTATUS("Completed");
		task.setTaskUpdateDate(now.format(TASK_UPDATE_FORMAT));
		currentSession().update(task);

		Update_Todays_Progress log = buildProgressEntry(
				task, fullname, now.format(PROGRESS_DATE_FORMAT), "Task Completed", "Completed");
		currentSession().save(log);
		bumpTaskRevision(task, user, null);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> getProjects(MobileUserClaims user, String searchQuery) {
		String filter = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
		List<Map<String, Object>> result = new ArrayList<>();
		List<ProjectData> projectRows = currentSession()
				.createQuery("FROM ProjectData ORDER BY SR_NO DESC", ProjectData.class).list();
		for (ProjectData pd : projectRows) {
			if (!canReadProject(pd, user)) continue;
			String customer = nonEmptyOrDefault(pd.getCUSTOMERNAME(), "General");
			String suite = nonEmptyOrDefault(pd.getPRODUCTSUIT(), "NA");
			String tool = nonEmptyOrDefault(pd.getPRODUCTTOOL(), "NA");
			ProjectSummary summary = new ProjectSummary(customer, suite, tool, pd.getFUNCTION_NAME());
			summary.attachProjectData(pd, currentSession().get(MobileProjectApiState.class, pd.getSR_NO()));
			if (!filter.isEmpty() && !summary.matches(filter)) {
				continue;
			}
			for (DaywiseTask task : queryProjectTasks(pd, user)) summary.recordTask(task);
			result.add(summary.toMap());
		}
		return result;
	}

	private ProjectData resolveProject(DaywiseTask task) {
		return task.getPROJECT_ID() == null ? null
				: currentSession().get(ProjectData.class, task.getPROJECT_ID());
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> getProjectTasks(
			String customer, String productSuit, String productTool, MobileUserClaims user) {
		if (isBlank(customer) || isBlank(productSuit) || isBlank(productTool)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"customer, productSuit, and productTool are required");
		}
		String fullname = requireFullname(user);
		boolean privileged = isPrivilegedRole(user.getRole());

		StringBuilder hql = new StringBuilder(
				"FROM DaywiseTask WHERE CUSTOMERNAME = :customer AND PRODUCTSUIT = :suite AND PRODUCTTOOL = :tool ");
		if (!privileged) {
			hql.append("AND (DEVELOPER_NAME = :fullname OR ASSIGNBY = :fullname "
					+ "OR TEAM_LEADER = :fullname OR MANAGER_NAME = :fullname OR TESTER_NAME = :fullname) ");
		}
		hql.append("ORDER BY SR_NO DESC");

		Query query = currentSession().createQuery(hql.toString());
		query.setParameter("customer", customer.trim());
		query.setParameter("suite", productSuit.trim());
		query.setParameter("tool", productTool.trim());
		if (!privileged) {
			query.setParameter("fullname", fullname);
		}
		List<DaywiseTask> rows = filterTasksForCompany(query.list(), user);
		if (!privileged) rows.removeIf(task -> !canAccessTask(task, user));
		return toTaskMaps(rows, user);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> getProjectTasks(int projectId, MobileUserClaims user) {
		ProjectData project = requireEntity(currentSession(), ProjectData.class, projectId, "Project not found");
		ensureProjectAccess(project, user);
		return toTaskMaps(queryProjectTasks(project, user), user);
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getProjectTasksPage(int projectId, String cursor, int requestedLimit,
			MobileUserClaims user) {
		return getProjectTasksPage(projectId, cursor, requestedLimit, null, null, user);
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getProjectTasksPage(int projectId, String cursor, int requestedLimit,
			String q, Integer assigneeId, MobileUserClaims user) {
		ProjectData project = requireEntity(currentSession(), ProjectData.class, projectId, "Project not found");
		ensureProjectAccess(project, user);
		loginmaster actor = requireActorAccount(user);
		if (assigneeId != null && assigneeId <= 0) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"assigneeId must be a positive employee ID");
		}
		String queryFilter = trimOrEmpty(q);
		CursorBinding binding = CursorBinding.forProjectTasks(
				actor.getCOMPANY(), actor.getLOGINID(), projectId, assigneeId, queryFilter);
		Integer beforeId = opaqueCursor.decode(cursor, binding);

		int limit = Math.max(1, Math.min(requestedLimit, 100));
		List<DaywiseTask> scopedTasks = queryProjectTasks(project, user);
		String lowerQuery = queryFilter.toLowerCase(Locale.ROOT);

		List<DaywiseTask> filtered = new ArrayList<>();
		for (DaywiseTask row : scopedTasks) {
			if (assigneeId != null) {
				Integer taskAssigneeId = resolvedAssigneeId(row, actor.getCOMPANY());
				if (!assigneeId.equals(taskAssigneeId)) {
					continue;
				}
			}
			if (!lowerQuery.isEmpty() && !matchesTaskQuery(row, lowerQuery)) {
				continue;
			}
			if (beforeId != null && row.getSR_NO() >= beforeId) {
				continue;
			}
			filtered.add(row);
			if (filtered.size() > limit) {
				break;
			}
		}

		boolean hasMore = filtered.size() > limit;
		List<DaywiseTask> rows = hasMore ? new ArrayList<>(filtered.subList(0, limit)) : filtered;
		Map<String, Object> page = new LinkedHashMap<>();
		if (assigneeId != null) {
			page.put("assigneeId", assigneeId);
		}
		page.put("items", toTaskMaps(rows, user));
		page.put("nextCursor", hasMore && !rows.isEmpty()
				? opaqueCursor.encode(rows.get(rows.size() - 1).getSR_NO(), binding)
				: null);
		return page;
	}

	@SuppressWarnings("unchecked")
	private List<DaywiseTask> queryProjectTasks(ProjectData project, MobileUserClaims user) {
		return queryProjectTasks(project, user, null, 0);
	}

	@SuppressWarnings("unchecked")
	private List<DaywiseTask> queryProjectTasks(ProjectData project, MobileUserClaims user,
			Integer beforeId, int maxRows) {
		StringBuilder hql = new StringBuilder("FROM DaywiseTask WHERE PROJECT_ID = :projectId");
		if (beforeId != null) hql.append(" AND SR_NO < :beforeId");
		hql.append(" ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		query.setParameter("projectId", project.getSR_NO());
		if (beforeId != null) query.setParameter("beforeId", beforeId);
		List<DaywiseTask> rows = filterTasksForCompany(query.list(), user);

		boolean companyWide = hasCompanyWideProjectAccess(user.getRole());
		if (!companyWide) {
			loginmaster actor = requireActorAccount(user);
			MobileProjectApiState projectState = currentSession().get(MobileProjectApiState.class, project.getSR_NO());
			if (projectState != null) {
				DirectoryGraph graph = hierarchyResolver.buildGraph(
						actor.getCOMPANY(), companyDirectory(actor.getCOMPANY()));
				Set<Integer> assigneeIds = collectProjectAssigneeIds(rows, actor.getCOMPANY());
				ScopeResult scopeResult = hierarchyResolver.resolveProjectScope(
						actor, projectState, graph, assigneeIds);
				List<DaywiseTask> branchVisible = new ArrayList<>(rows.size());
				for (DaywiseTask row : rows) {
					Integer rowAssigneeId = resolvedAssigneeId(row, actor.getCOMPANY());
					boolean inBranch = rowAssigneeId != null
							&& scopeResult.visibleTaskAssigneeIds.contains(rowAssigneeId);
					if (inBranch || isTaskAssignee(row, user)
							|| matchesEmployeeName(row.getTESTER_NAME(), actor)
							|| matchesEmployeeName(row.getASSIGNBY(), actor)) {
						branchVisible.add(row);
					}
				}
				rows = branchVisible;
			} else if (!hasFullProjectAccess(project, user)) {
				List<DaywiseTask> visible = new ArrayList<>();
				for (DaywiseTask row : rows) {
					if (canAccessTask(row, user)) visible.add(row);
				}
				rows = visible;
			}
		}

		rows = visibleTasks(rows, user);
		if (maxRows > 0 && rows.size() > maxRows) {
			rows = new ArrayList<>(rows.subList(0, maxRows));
		}
		return rows;
	}

	public Map<String, Object> createProject(MobileCreateProjectRequest req, MobileUserClaims user) {
		return createProject(req, user, null);
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> createProject(
			MobileCreateProjectRequest req, MobileUserClaims user, String idempotencyKey) {
		requireProjectCreator(user, "projects.create");
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Project payload is required");
		}
		String key = trimOrEmpty(idempotencyKey);
		if (key.length() > 128) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_idempotency_key",
					"Idempotency-Key must be at most 128 characters");
		}

		loginmaster actor = requireActorAccount(user, !key.isEmpty());
		String payloadHash = projectPayloadHash(req);
		if (!key.isEmpty()) {
			List<MobileProjectApiState> prior = currentSession().createQuery(
					"FROM MobileProjectApiState WHERE LOWER(company) = LOWER(:company) "
							+ "AND actorLoginId = :actorId AND idempotencyKey = :key",
					MobileProjectApiState.class)
					.setParameter("company", actor.getCOMPANY())
					.setParameter("actorId", actor.getLOGINID())
					.setParameter("key", key)
					.list();
			if (!prior.isEmpty()) {
				MobileProjectApiState existingState = prior.get(0);
				if (!payloadHash.equals(existingState.getPayloadHash())) {
					throw new MobileApiException(HttpStatus.CONFLICT, "idempotency_conflict",
							"This Idempotency-Key was already used with a different project payload");
				}
				ProjectData existingPd = currentSession().get(ProjectData.class, existingState.getProjectSrNo());
				if (existingPd == null) {
					throw new MobileApiException(HttpStatus.CONFLICT, "idempotency_record_stale",
							"The original project for this Idempotency-Key no longer exists");
				}
				ProjectSummary summary = new ProjectSummary(
						nonEmptyOrDefault(existingPd.getCUSTOMERNAME(), "General"),
						nonEmptyOrDefault(existingPd.getPRODUCTSUIT(), "NA"),
						nonEmptyOrDefault(existingPd.getPRODUCTTOOL(), "NA"),
						existingPd.getFUNCTION_NAME());
				summary.attachProjectData(existingPd, existingState);
				return summary.toMap();
			}
		}

		String projectName = trimOrEmpty(req.getProjectName());
		String customerName = trimOrEmpty(req.getCustomerName());
		String functionName = trimOrEmpty(req.getFunctionName());
		String responsibility = trimOrEmpty(req.getResponsibility());
		String productSuit = trimOrEmpty(req.getProductSuit());
		String productTool = trimOrEmpty(req.getProductTool());

		if (projectName.isEmpty() || customerName.isEmpty() || functionName.isEmpty()
				|| productSuit.isEmpty() || productTool.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"projectName, customerName, functionName, productSuit, and productTool are required");
		}

		List<loginmaster> companyUsers = companyDirectory(actor.getCOMPANY());
		loginmaster projectManager = isBlank(req.getProjectManagerId()) ? actor
				: resolveEmployeeById(req.getProjectManagerId(), companyUsers, true);
		if (projectManager == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_project_manager",
					"projectManagerId must identify one active employee in the project company");
		}
		boolean canPickOtherManager = "Admin".equalsIgnoreCase(user.getRole()) || "MD".equalsIgnoreCase(user.getRole());
		if (projectManager.getLOGINID() != actor.getLOGINID() && !canPickOtherManager) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only Admin or MD can assign a different project manager");
		}

		loginmaster teamLead = null;
		if (!isBlank(req.getTeamLeadId())) {
			teamLead = resolveEmployeeById(req.getTeamLeadId(), companyUsers, true);
			if (teamLead == null) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_team_lead",
						"teamLeadId must identify one active employee in the project company");
			}
			DirectoryGraph graph = hierarchyResolver.buildGraph(actor.getCOMPANY(), companyUsers);
			Integer leadManager = graph.managerById.get(teamLead.getLOGINID());
			if (teamLead.getLOGINID() != projectManager.getLOGINID()
					&& leadManager != null
					&& !leadManager.equals(projectManager.getLOGINID())
					&& !graph.isInSubtree(projectManager.getLOGINID(), teamLead.getLOGINID())) {
				throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
						"teamLeadId must belong to the project manager's managed team");
			}
		}

		Query dupQuery = currentSession().createQuery(
				"FROM ProjectData WHERE PRODUCTSUIT = :suite AND PRODUCTTOOL = :tool "
						+ "AND CUSTOMERNAME = :customer AND PROJECTNAME = :project AND FUNCTION_NAME = :fn");
		dupQuery.setParameter("suite", productSuit);
		dupQuery.setParameter("tool", productTool);
		dupQuery.setParameter("customer", customerName);
		dupQuery.setParameter("project", projectName);
		dupQuery.setParameter("fn", functionName);
		List<ProjectData> existing = dupQuery.list();
		if (!existing.isEmpty()) {
			throw new MobileApiException(HttpStatus.CONFLICT, "duplicate_project",
					"A project with these details already exists");
		}

		Integer maxSrNo = (Integer) currentSession()
				.createQuery("SELECT MAX(SR_NO) FROM ProjectData")
				.uniqueResult();
		int nextSrNo = maxSrNo == null ? 1 : maxSrNo + 1;

		ProjectData pd = new ProjectData();
		pd.setSR_NO(nextSrNo);
		pd.setTask_ID(customerName + "-" + nextSrNo);
		pd.setPROJECTNAME(projectName);
		pd.setCUSTOMERNAME(customerName);
		pd.setFUNCTION_NAME(functionName);
		pd.setRESPONSIBILITY(responsibility.isEmpty() ? "NA" : responsibility);
		pd.setPRODUCTSUIT(productSuit);
		pd.setPRODUCTTOOL(productTool);
		pd.setSUBMITTEDBY(requireFullname(user));
		currentSession().save(pd);

		LocalDateTime now = LocalDateTime.now();
		MobileProjectApiState projectState = new MobileProjectApiState();
		projectState.setProjectSrNo(pd.getSR_NO());
		projectState.setCompany(actor.getCOMPANY());
		projectState.setActorLoginId(actor.getLOGINID());
		projectState.setProjectManagerLoginId(projectManager.getLOGINID());
		projectState.setTeamLeadLoginId(teamLead == null ? null : teamLead.getLOGINID());
		projectState.setIdempotencyKey(key.isEmpty() ? null : key);
		projectState.setPayloadHash(key.isEmpty() ? null : payloadHash);
		projectState.setRevision(1L);
		projectState.setCreatedAt(now);
		projectState.setUpdatedAt(now);
		currentSession().save(projectState);
		currentSession().flush();

		ProjectSummary summary = new ProjectSummary(customerName, productSuit, productTool, functionName);
		summary.attachProjectData(pd, projectState);
		return summary.toMap();
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getProjectStaffingOptions(
			String rawRole, String q, String after,
			Integer projectManagerId, Integer projectId, MobileUserClaims user) {
		loginmaster actor = requireActorAccount(user);
		String role = trimOrEmpty(rawRole).toLowerCase(Locale.ROOT);
		if (!"manager".equals(role) && !"lead".equals(role)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"role must be manager or lead");
		}
		boolean isCompanyAdmin = "MD".equalsIgnoreCase(user.getRole()) || "Admin".equalsIgnoreCase(user.getRole());
		List<loginmaster> companyUsers = companyDirectory(actor.getCOMPANY());
		DirectoryGraph graph = hierarchyResolver.buildGraph(actor.getCOMPANY(), companyUsers);

		Integer effectivePmId = null;
		Set<Integer> candidateIds = new TreeSet<>();

		if ("manager".equals(role)) {
			if (!isCompanyAdmin) {
				throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
						"Only MD or Admin can select a project manager");
			}
			candidateIds.addAll(graph.activeById.keySet());
		} else {
			if (projectId != null) {
				ProjectData project = requireEntity(currentSession(), ProjectData.class, projectId, "Project not found");
				if (!projectBelongsToCompany(project, actor.getCOMPANY())) {
					throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
							"Project is outside the authenticated company");
				}
				MobileProjectApiState projectState = currentSession().get(MobileProjectApiState.class, projectId);
				if (projectState == null) {
					throw new MobileApiException(HttpStatus.CONFLICT, "project_staffing_missing",
							"Project staffing state is missing; run legacy reconciliation first");
				}
				if (!isCompanyAdmin && projectState.getProjectManagerLoginId() != actor.getLOGINID()) {
					throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
							"Only MD, Admin, or the project's manager can select a Team Lead");
				}
				if (projectManagerId != null && !projectManagerId.equals(projectState.getProjectManagerLoginId())) {
					throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
							"projectManagerId does not match the authorized project");
				}
				effectivePmId = projectState.getProjectManagerLoginId();
			} else {
				requireProjectCreator(user, "projects.staffing.manage");
				if (projectManagerId != null) {
					if (!isCompanyAdmin && projectManagerId.intValue() != actor.getLOGINID()) {
						throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
								"Only MD or Admin can query staffing options for another project manager");
					}
					if (!graph.activeById.containsKey(projectManagerId)) {
						throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_project_manager",
								"projectManagerId must identify one active employee in the company");
					}
					effectivePmId = projectManagerId;
				} else {
					effectivePmId = actor.getLOGINID();
				}
			}

			Set<Integer> subtree = effectivePmId == null ? Collections.emptySet() : graph.collectSubtree(effectivePmId);
			if (!subtree.isEmpty()) {
				candidateIds.addAll(subtree);
			} else {
				for (Integer id : graph.activeById.keySet()) {
					if (!id.equals(effectivePmId)) {
						candidateIds.add(id);
					}
				}
			}
			for (Integer id : graph.activeById.keySet()) {
				if (id.equals(effectivePmId)) continue;
				Integer mgr = graph.managerById.get(id);
				if (mgr == null && "Team Lead".equalsIgnoreCase(trimOrEmpty(graph.activeById.get(id).getROLE_TYPE()))) {
					candidateIds.add(id);
				}
			}
		}

		String queryFilter = trimOrEmpty(q);
		String lowerQuery = queryFilter.toLowerCase(Locale.ROOT);
		CursorBinding binding = CursorBinding.forStaffingOptions(
				actor.getCOMPANY(), actor.getLOGINID(), role, effectivePmId, projectId, queryFilter);
		Integer afterId = opaqueCursor.decode(after, binding);

		List<Map<String, Object>> items = new ArrayList<>(MobileHierarchyResolver.DEFAULT_PAGE_SIZE);
		Integer nextLastId = null;
		boolean hasMore = false;
		for (Integer id : candidateIds) {
			if (afterId != null && id <= afterId) continue;
			loginmaster emp = graph.activeById.get(id);
			if (emp == null) continue;
			String name = nonEmptyOrDefault(emp.getFULL_NAME(), trimOrEmpty(emp.getUSERNAME()));
			String dept = nonEmptyOrDefault(emp.getDEPARTMENT(), "NA");
			String username = trimOrEmpty(emp.getUSERNAME());
			if (!lowerQuery.isEmpty()
					&& !name.toLowerCase(Locale.ROOT).contains(lowerQuery)
					&& !dept.toLowerCase(Locale.ROOT).contains(lowerQuery)
					&& !username.toLowerCase(Locale.ROOT).contains(lowerQuery)) {
				continue;
			}
			if (items.size() < MobileHierarchyResolver.DEFAULT_PAGE_SIZE) {
				Map<String, Object> row = new LinkedHashMap<>();
				row.put("id", emp.getLOGINID());
				row.put("name", name);
				row.put("department", dept);
				items.add(row);
				nextLastId = emp.getLOGINID();
			} else {
				hasMore = true;
				break;
			}
		}

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("role", role);
		response.put("items", items);
		response.put("nextCursor", hasMore && nextLastId != null
				? opaqueCursor.encode(nextLastId, binding)
				: null);
		return response;
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> updateProjectStaffing(
			int projectId,
			MobileUpdateProjectStaffingRequest req,
			MobileUserClaims user,
			String idempotencyKey) {
		String key = trimOrEmpty(idempotencyKey);
		if (key.isEmpty() || key.length() > 128) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_idempotency_key",
					"Idempotency-Key header (1 to 128 characters) is required");
		}
		if (req == null || req.getRevision() == null || req.getRevision() < 1L) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"revision (>= 1) is required");
		}
		loginmaster actor = requireActorAccount(user, true);
		ProjectData project = requireEntity(currentSession(), ProjectData.class, projectId, "Project not found");
		if (!projectBelongsToCompany(project, actor.getCOMPANY())) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Project is outside the authenticated company");
		}
		MobileProjectApiState state = currentSession().get(
				MobileProjectApiState.class, projectId, LockMode.PESSIMISTIC_WRITE);
		if (state == null) {
			throw new MobileApiException(HttpStatus.CONFLICT, "project_staffing_missing",
					"Project staffing state is missing; run legacy reconciliation first");
		}
		if (!canSetProjectTeamLead(project, state, user, actor)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only MD, Admin, or the assigned Project Manager can update project staffing");
		}

		String rawLeadId = trimOrEmpty(req.getTeamLeadId());
		String payloadHash = sha256(rawLeadId + "\u001f" + req.getRevision());

		List<MobileProjectStaffingEvent> prior = currentSession().createQuery(
				"FROM MobileProjectStaffingEvent WHERE projectSrNo = :projectId "
						+ "AND LOWER(company) = LOWER(:company) AND actorLoginId = :actorId AND idempotencyKey = :key",
				MobileProjectStaffingEvent.class)
				.setParameter("projectId", projectId)
				.setParameter("company", state.getCompany())
				.setParameter("actorId", actor.getLOGINID())
				.setParameter("key", key)
				.list();
		List<loginmaster> companyUsers = companyDirectory(state.getCompany());
		DirectoryGraph graph = hierarchyResolver.buildGraph(state.getCompany(), companyUsers);

		if (!prior.isEmpty()) {
			MobileProjectStaffingEvent existingEvent = prior.get(0);
			if (!payloadHash.equals(existingEvent.getPayloadHash())) {
				throw new MobileApiException(HttpStatus.CONFLICT, "idempotency_conflict",
						"This Idempotency-Key was already used with a different staffing payload");
			}
			Map<String, Object> receipt = new LinkedHashMap<>();
			receipt.put("id", projectId);
			receipt.put("staffing", buildProjectStaffing(project, state, user, actor, graph));
			return receipt;
		}

		Integer newLeadId = null;
		if (!rawLeadId.isEmpty()) {
			loginmaster lead = resolveEmployeeById(rawLeadId, companyUsers, true);
			if (lead == null) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_team_lead",
						"teamLeadId must identify one active employee in the project company");
			}
			Integer leadManager = graph.managerById.get(lead.getLOGINID());
			if (lead.getLOGINID() != state.getProjectManagerLoginId()
					&& leadManager != null
					&& !leadManager.equals(state.getProjectManagerLoginId())
					&& !graph.isInSubtree(state.getProjectManagerLoginId(), lead.getLOGINID())) {
				throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
						"teamLeadId must belong to the project manager's managed team");
			}
			newLeadId = lead.getLOGINID();
		}

		Integer previousLeadId = state.getTeamLeadLoginId();
		long expectedRevision = req.getRevision();
		LocalDateTime now = LocalDateTime.now();
		int updated = currentSession().createQuery(
				"UPDATE MobileProjectApiState SET teamLeadLoginId = :leadId, "
						+ "revision = revision + 1, updatedAt = :now "
						+ "WHERE projectSrNo = :projectId AND revision = :expectedRevision")
				.setParameter("leadId", newLeadId)
				.setParameter("now", now)
				.setParameter("projectId", projectId)
				.setParameter("expectedRevision", expectedRevision)
				.executeUpdate();
		if (updated != 1) {
			throw new MobileApiException(HttpStatus.CONFLICT, "stale_project_revision",
					"Project staffing changed since this revision was read; reload and retry");
		}
		currentSession().refresh(state);

		MobileProjectStaffingEvent event = new MobileProjectStaffingEvent();
		event.setProjectSrNo(projectId);
		event.setRevision(state.getRevision());
		event.setCompany(state.getCompany());
		event.setActorLoginId(actor.getLOGINID());
		event.setProjectManagerLoginId(state.getProjectManagerLoginId());
		event.setPreviousTeamLeadLoginId(previousLeadId);
		event.setTeamLeadLoginId(newLeadId);
		event.setIdempotencyKey(key);
		event.setPayloadHash(payloadHash);
		event.setCreatedAt(now);
		currentSession().save(event);

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("id", projectId);
		response.put("staffing", buildProjectStaffing(project, state, user, actor, graph));
		return response;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getProjectTeam(int projectId, String afterCursor, MobileUserClaims user) {
		return getProjectTeam(projectId, afterCursor, null, user);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getProjectTeam(int projectId, String afterCursor, String q, MobileUserClaims user) {
		ProjectData project = requireEntity(currentSession(), ProjectData.class, projectId, "Project not found");
		loginmaster actor = requireActorAccount(user);
		if (!projectBelongsToCompany(project, actor.getCOMPANY())) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Project access is limited to the authenticated company and its project members");
		}
		MobileProjectApiState projectState = currentSession().get(MobileProjectApiState.class, projectId);
		if (projectState == null) {
			ensureProjectAccess(project, user);
		}

		List<DaywiseTask> rawProjectTasks = filterTasksForCompany(currentSession().createQuery(
				"FROM DaywiseTask WHERE PROJECT_ID = :projectId ORDER BY SR_NO DESC", DaywiseTask.class)
				.setParameter("projectId", projectId)
				.list(), user);

		List<loginmaster> companyUsers = companyDirectory(actor.getCOMPANY());
		DirectoryGraph graph = hierarchyResolver.buildGraph(actor.getCOMPANY(), companyUsers);
		Set<Integer> allProjectAssigneeIds = collectProjectAssigneeIds(rawProjectTasks, actor.getCOMPANY());

		ScopeResult scopeResult;
		if (projectState != null) {
			scopeResult = hierarchyResolver.resolveProjectScope(actor, projectState, graph, allProjectAssigneeIds);
		} else {
			scopeResult = hierarchyResolver.resolveDirectoryScope(actor, graph, List.of(), Map.of());
		}

		if (scopeResult.memberIds.isEmpty() && !hasCompanyWideProjectAccess(user.getRole())) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Project access is limited to the authenticated company and its project members");
		}

		String queryFilter = trimOrEmpty(q);
		CursorBinding binding = CursorBinding.forProjectTeam(
				actor.getCOMPANY(), actor.getLOGINID(), projectId, queryFilter);
		Integer afterId = opaqueCursor.decode(afterCursor, binding);
		HierarchyPage page = hierarchyResolver.paginateHierarchy(
				scopeResult, graph, afterId,
				MobileHierarchyResolver.DEFAULT_PAGE_SIZE,
				MobileHierarchyResolver.MAX_ANCESTORS,
				queryFilter);

		List<DaywiseTask> visibleProjectTasks = queryProjectTasks(project, user);
		Map<Integer, List<DaywiseTask>> visibleTasksByAssignee = new HashMap<>();
		Map<Integer, MobileTaskApiState> apiStateByTaskId = loadTaskApiStateMap(visibleProjectTasks);
		for (DaywiseTask task : visibleProjectTasks) {
			MobileTaskApiState taskState = apiStateByTaskId.get(task.getSR_NO());
			Integer assigneeId = taskState != null && taskState.getAssigneeLoginId() != null
					? taskState.getAssigneeLoginId()
					: uniqueLoginIdForFullName(task.getDEVELOPER_NAME(), actor.getCOMPANY());
			if (assigneeId != null) {
				visibleTasksByAssignee.computeIfAbsent(assigneeId, k -> new ArrayList<>()).add(task);
			}
		}

		Instant now = Instant.now();
		List<Map<String, Object>> itemsWithTasks = new ArrayList<>(page.items.size());
		for (Map<String, Object> node : page.items) {
			Map<String, Object> copy = new LinkedHashMap<>(node);
			int memberId = ((Number) node.get("id")).intValue();
			copy.put("tasks", buildMemberTaskSummary(
					projectId, memberId, visibleTasksByAssignee.getOrDefault(memberId, List.of()),
					apiStateByTaskId, now));
			itemsWithTasks.add(copy);
		}

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("scope", "project");
		response.put("projectId", projectId);
		response.put("total", page.total);
		response.put("ancestors", page.ancestors);
		response.put("items", itemsWithTasks);
		response.put("nextCursor", page.nextLastId == null ? null : opaqueCursor.encode(page.nextLastId, binding));
		return response;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getAssignOptions(MobileUserClaims user, String searchQuery) {
		return getAssignOptions(user, searchQuery, null);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getAssignOptions(MobileUserClaims user, String searchQuery, Integer projectId) {
		loginmaster actor = requireActorAccount(user);
		List<loginmaster> companyUsers = companyDirectory(actor.getCOMPANY());
		DirectoryGraph graph = hierarchyResolver.buildGraph(actor.getCOMPANY(), companyUsers);

		Set<Integer> allowedIds;
		if (projectId != null) {
			ProjectData project = requireEntity(currentSession(), ProjectData.class, projectId, "Project not found");
			requireProjectAssignmentAccess(project, user);
			MobileProjectApiState projectState = currentSession().get(MobileProjectApiState.class, projectId);
			allowedIds = resolveEligibleProjectAssigneesWithFallback(actor, project, projectState, graph);
		} else {
			allowedIds = resolveAuthorizedStandaloneAssignees(actor, graph);
		}

		String filter = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
		List<Map<String, Object>> assignees = new ArrayList<>();
		for (Integer id : allowedIds) {
			loginmaster lm = graph.activeById.get(id);
			if (lm == null) continue;
			String fullname = trimOrEmpty(lm.getFULL_NAME());
			String username = trimOrEmpty(lm.getUSERNAME());
			if (fullname.isEmpty()) {
				continue;
			}
			if (!filter.isEmpty() && !fullname.toLowerCase(Locale.ROOT).contains(filter)
					&& !username.toLowerCase(Locale.ROOT).contains(filter)) {
				continue;
			}
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("id", lm.getLOGINID());
			row.put("employeeId", Integer.toString(lm.getLOGINID()));
			row.put("assigneeId", Integer.toString(lm.getLOGINID()));
			row.put("username", username);
			row.put("fullname", fullname);
			row.put("role", nonEmptyOrDefault(lm.getROLE_TYPE(), "NA"));
			row.put("designation", nonEmptyOrDefault(lm.getDESIGNATION(), "NA"));
			row.put("department", nonEmptyOrDefault(lm.getDEPARTMENT(), "NA"));
			assignees.add(row);
		}

		List<Object> rawFunctions = currentSession()
				.createSQLQuery("SELECT DISTINCT FUNCTION_NAME FROM functionmaster ORDER BY FUNCTION_NAME ASC")
				.list();
		List<String> functions = new ArrayList<>(rawFunctions.size());
		for (Object fn : rawFunctions) {
			if (fn != null && !fn.toString().trim().isEmpty()) {
				functions.add(fn.toString().trim());
			}
		}

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("assignees", assignees);
		response.put("functions", functions);
		return response;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getAssignOptions(
			MobileUserClaims user,
			String searchQuery,
			Integer projectId,
			String scope,
			String afterCursor,
			Integer taskId) {
		String normalizedScope = trimOrEmpty(scope).toLowerCase(Locale.ROOT);
		if (normalizedScope.isEmpty()) {
			if (afterCursor != null || taskId != null) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
						"scope is required when using after or taskId");
			}
			return getAssignOptions(user, searchQuery, projectId);
		}
		if ("team".equals(normalizedScope)) {
			return getStandaloneAssignOptions(user, searchQuery, projectId, afterCursor, taskId);
		}
		if (!"project".equals(normalizedScope)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"scope must be 'project' or 'team'");
		}
		if (projectId == null || projectId <= 0) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"projectId is required when scope=project");
		}

		loginmaster actor = requireActorAccount(user);
		ProjectData project = requireEntity(currentSession(), ProjectData.class, projectId, "Project not found");
		requireProjectAssignmentAccess(project, user);

		DaywiseTask reassignTask = null;
		if (taskId != null) {
			if (taskId <= 0) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
						"taskId must be a positive task ID");
			}
			reassignTask = requireAuthorizedTask(taskId, user);
			if (reassignTask.getPROJECT_ID() == null || reassignTask.getPROJECT_ID().intValue() != projectId.intValue()) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
						"taskId does not belong to the specified project");
			}
			if (!canManageTask(reassignTask, user)) {
				throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
						"Only the assigner, team leader, manager, or admin can reassign this task");
			}
			if (isClosed(reassignTask)) {
				throw new MobileApiException(HttpStatus.CONFLICT, "task_closed",
						"Closed tasks cannot be reassigned");
			}
			if (completions.scope(taskId, false) != null) {
				throw MobileTaskCompletionService.conflict("Update the enrollment before reassigning this task");
			}
		}

		List<loginmaster> companyUsers = companyDirectory(actor.getCOMPANY());
		DirectoryGraph graph = hierarchyResolver.buildGraph(actor.getCOMPANY(), companyUsers);
		MobileProjectApiState projectState = currentSession().get(MobileProjectApiState.class, projectId);
		Set<Integer> eligibleIds = resolveEligibleProjectAssigneesWithFallback(actor, project, projectState, graph);

		String queryFilter = trimOrEmpty(searchQuery);
		String lowerQuery = queryFilter.toLowerCase(Locale.ROOT);
		CursorBinding binding = CursorBinding.forAssignOptions(
				actor.getCOMPANY(), actor.getLOGINID(), "project", projectId, taskId, queryFilter);
		Integer afterId = opaqueCursor.decode(afterCursor, binding);

		List<Map<String, Object>> items = new ArrayList<>(MobileHierarchyResolver.DEFAULT_PAGE_SIZE);
		Integer nextLastId = null;
		boolean hasMore = false;
		for (Integer id : eligibleIds) {
			if (afterId != null && id <= afterId) continue;
			loginmaster emp = graph.activeById.get(id);
			if (emp == null) continue;
			String name = nonEmptyOrDefault(emp.getFULL_NAME(), trimOrEmpty(emp.getUSERNAME()));
			String username = trimOrEmpty(emp.getUSERNAME());
			String roleLabel = nonEmptyOrDefault(emp.getDESIGNATION(), nonEmptyOrDefault(emp.getROLE_TYPE(), "Employee"));
			String dept = nonEmptyOrDefault(emp.getDEPARTMENT(), "NA");
			if (!lowerQuery.isEmpty()
					&& !name.toLowerCase(Locale.ROOT).contains(lowerQuery)
					&& !username.toLowerCase(Locale.ROOT).contains(lowerQuery)
					&& !roleLabel.toLowerCase(Locale.ROOT).contains(lowerQuery)
					&& !dept.toLowerCase(Locale.ROOT).contains(lowerQuery)) {
				continue;
			}
			if (items.size() < MobileHierarchyResolver.DEFAULT_PAGE_SIZE) {
				items.add(toAssignOptionItem(emp, projectState, graph));
				nextLastId = emp.getLOGINID();
			} else {
				hasMore = true;
				break;
			}
		}

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("scope", "project");
		response.put("projectId", projectId);
		if (reassignTask != null) {
			response.put("taskId", reassignTask.getSR_NO());
			response.put("revision", Long.toString(currentTaskRevision(reassignTask)));
		}
		response.put("items", items);
		response.put("nextCursor", hasMore && nextLastId != null
				? opaqueCursor.encode(nextLastId, binding)
				: null);
		return response;
	}

	private Map<String, Object> getStandaloneAssignOptions(
			MobileUserClaims user,
			String searchQuery,
			Integer projectId,
			String afterCursor,
			Integer taskId) {
		if (projectId != null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"projectId cannot be used with scope=team");
		}
		loginmaster actor = requireActorAccount(user);
		DaywiseTask reassignTask = null;
		if (taskId != null) {
			if (taskId <= 0) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
						"taskId must be a positive task ID");
			}
			reassignTask = requireAuthorizedTask(taskId, user);
			if (reassignTask.getPROJECT_ID() != null) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
						"taskId belongs to a project; use scope=project");
			}
			if (!canManageTask(reassignTask, user)) {
				throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
						"Only the assigner, team leader, manager, or admin can reassign this task");
			}
			if (isClosed(reassignTask)) {
				throw new MobileApiException(HttpStatus.CONFLICT, "task_closed",
						"Closed tasks cannot be reassigned");
			}
			if (completions.scope(taskId, false) != null) {
				throw MobileTaskCompletionService.conflict("Update the enrollment before reassigning this task");
			}
		}

		List<loginmaster> companyUsers = companyDirectory(actor.getCOMPANY());
		DirectoryGraph graph = hierarchyResolver.buildGraph(actor.getCOMPANY(), companyUsers);
		ScopeResult dirScope = resolveStandaloneDirectoryScope(actor, graph);

		String queryFilter = trimOrEmpty(searchQuery);
		String lowerQuery = queryFilter.toLowerCase(Locale.ROOT);
		CursorBinding binding = CursorBinding.forAssignOptions(
				actor.getCOMPANY(), actor.getLOGINID(), "team", null, taskId, queryFilter);
		Integer afterId = opaqueCursor.decode(afterCursor, binding);

		List<Map<String, Object>> items = new ArrayList<>(MobileHierarchyResolver.DEFAULT_PAGE_SIZE);
		Integer nextLastId = null;
		boolean hasMore = false;
		for (Integer id : dirScope.memberIds) {
			if (afterId != null && id <= afterId) continue;
			loginmaster emp = graph.activeById.get(id);
			if (emp == null) continue;
			String name = nonEmptyOrDefault(emp.getFULL_NAME(), trimOrEmpty(emp.getUSERNAME()));
			String username = trimOrEmpty(emp.getUSERNAME());
			String roleLabel = nonEmptyOrDefault(emp.getDESIGNATION(), nonEmptyOrDefault(emp.getROLE_TYPE(), "Employee"));
			String dept = nonEmptyOrDefault(emp.getDEPARTMENT(), "NA");
			if (!lowerQuery.isEmpty()
					&& !name.toLowerCase(Locale.ROOT).contains(lowerQuery)
					&& !username.toLowerCase(Locale.ROOT).contains(lowerQuery)
					&& !roleLabel.toLowerCase(Locale.ROOT).contains(lowerQuery)
					&& !dept.toLowerCase(Locale.ROOT).contains(lowerQuery)) {
				continue;
			}
			if (items.size() < MobileHierarchyResolver.DEFAULT_PAGE_SIZE) {
				items.add(toAssignOptionItem(emp, null, graph));
				nextLastId = emp.getLOGINID();
			} else {
				hasMore = true;
				break;
			}
		}

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("scope", dirScope.scope);
		if (reassignTask != null) {
			response.put("taskId", reassignTask.getSR_NO());
			response.put("revision", Long.toString(currentTaskRevision(reassignTask)));
		}
		response.put("items", items);
		response.put("nextCursor", hasMore && nextLastId != null
				? opaqueCursor.encode(nextLastId, binding)
				: null);
		return response;
	}

	private static Map<String, Object> toAssignOptionItem(
			loginmaster emp, MobileProjectApiState projectState, DirectoryGraph graph) {
		String name = nonEmptyOrDefault(emp.getFULL_NAME(), trimOrEmpty(emp.getUSERNAME()));
		String roleLabel = nonEmptyOrDefault(emp.getDESIGNATION(), nonEmptyOrDefault(emp.getROLE_TYPE(), "Employee"));
		String dept = nonEmptyOrDefault(emp.getDEPARTMENT(), "NA");
		Map<String, Object> item = new LinkedHashMap<>();
		item.put("id", emp.getLOGINID());
		item.put("name", name);
		item.put("role", roleLabel);
		item.put("department", dept);
		String leadName = resolveTeamLeadLabel(emp, projectState, graph);
		if (!leadName.isEmpty()) {
			item.put("teamLead", leadName);
		}
		String managerName = resolveManagerLabel(emp, projectState, graph);
		if (!managerName.isEmpty()) {
			item.put("manager", managerName);
		}
		return item;
	}

	public Map<String, Object> createTask(MobileCreateTaskRequest req, MobileUserClaims user) {
		return createTask(req, user, null);
	}

	public Map<String, Object> createTask(MobileCreateTaskRequest req, MobileUserClaims user, String idempotencyKey) {
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Task payload is required");
		}
		String key = trimOrEmpty(idempotencyKey);
		if (key.length() > 128) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_idempotency_key",
					"Idempotency-Key must be at most 128 characters");
		}
		loginmaster actor = requireActorAccount(user, !key.isEmpty());
		String payloadHash = taskPayloadHash(req);
		if (!key.isEmpty()) {
			@SuppressWarnings("unchecked")
			List<MobileTaskApiState> prior = currentSession().createQuery(
					"FROM MobileTaskApiState WHERE company = :company AND actorLoginId = :actorId AND idempotencyKey = :key")
					.setParameter("company", actor.getCOMPANY()).setParameter("actorId", actor.getLOGINID())
					.setParameter("key", key).list();
			if (!prior.isEmpty()) {
				MobileTaskApiState state = prior.get(0);
				if (!payloadHash.equals(state.getPayloadHash())) {
					throw new MobileApiException(HttpStatus.CONFLICT, "idempotency_conflict",
							"This Idempotency-Key was already used with a different task payload");
				}
				DaywiseTask existingTask = currentSession().get(DaywiseTask.class, state.getTaskSrNo());
				if (existingTask == null) {
					throw new MobileApiException(HttpStatus.CONFLICT, "idempotency_record_stale",
							"The original task for this Idempotency-Key no longer exists");
				}
				DaywiseTask authorizedExisting = requireAuthorizedTask(existingTask.getSR_NO(), user);
				Scope existingScope = completions.scope(authorizedExisting.getSR_NO(), false);
				return taskWithCompletion(authorizedExisting, existingScope,
						existingScope == null ? null : completions.actor(user), user);
			}
		}
		String customer = trimOrEmpty(req.getCustomer());
		String productSuit = trimOrEmpty(req.getProductSuit());
		String productTool = trimOrEmpty(req.getProductTool());
		ProjectData project = null;
		if (req.getProjectId() != null) {
			project = currentSession().get(ProjectData.class, req.getProjectId(), LockMode.PESSIMISTIC_WRITE);
			if (project == null) {
				throw new MobileApiException(HttpStatus.NOT_FOUND, "not_found", "Project not found");
			}
			requireProjectAssignmentAccess(project, user);
			customer = trimOrEmpty(project.getCUSTOMERNAME());
			productSuit = trimOrEmpty(project.getPRODUCTSUIT());
			productTool = trimOrEmpty(project.getPRODUCTTOOL());
		}
		String module = nonEmptyOrDefault(req.getModule(), trimOrEmpty(req.getTitle()));
		String description = trimOrEmpty(req.getDescription());
		List<loginmaster> companyEmployees = companyDirectory(actor.getCOMPANY());
		loginmaster assignee = !isBlank(req.getAssigneeId())
				? resolveEmployeeById(req.getAssigneeId(), companyEmployees, true)
				: resolveEmployeeByIdentifier(req.getAssignedTo(), companyEmployees, true);
		String assignedTo = assignee == null ? "" : trimOrEmpty(assignee.getFULL_NAME());
		boolean isMdActor = "MD".equalsIgnoreCase(trimOrEmpty(actor.getROLE_TYPE()));
		String dueAt = !isBlank(req.getDueAt()) ? req.getDueAt().trim() : trimOrEmpty(req.getEndDate());

		if (isMdActor) {
			if (module.isEmpty()) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
						"title or module is required");
			}
			String rawWeightage = trimOrEmpty(req.getWeightage());
			if (!rawWeightage.isEmpty()) {
				try {
					double weightValue = Double.parseDouble(rawWeightage);
					if (weightValue < 0 || weightValue > 100 || Double.isNaN(weightValue)) {
						throw new NumberFormatException("out of range");
					}
				} catch (NumberFormatException ex) {
					throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_weightage",
							"weightage must be a number between 0 and 100");
				}
			}
		} else if (customer.isEmpty() || productSuit.isEmpty() || productTool.isEmpty()
				|| module.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"customer, productSuit, productTool, and title or module are required");
		}
		if (assignedTo.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_assignee",
					"assigneeId or assignedTo must uniquely identify an active employee in the company");
		}
		MobileProjectApiState projectState = project == null
				? null
				: currentSession().get(MobileProjectApiState.class, project.getSR_NO());
		DirectoryGraph graph = hierarchyResolver.buildGraph(actor.getCOMPANY(), companyEmployees);
		if (project != null) {
			Set<Integer> eligible = resolveEligibleProjectAssigneesWithFallback(actor, project, projectState, graph);
			if (!eligible.contains(assignee.getLOGINID())) {
				throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
						"Assignee is outside the eligible team for this project");
			}
		} else {
			Set<Integer> allowedScope = resolveAuthorizedStandaloneAssignees(actor, graph);
			if (!allowedScope.contains(assignee.getLOGINID())) {
				throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
						"Assignee is outside your authorized workflow scope");
			}
		}
		if (project != null && dueAt.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "due_at_required",
					"dueAt is required for project task assignments");
		}
		if ((project != null || !isBlank(req.getDueAt())) && !isExplicitOffsetDateTime(dueAt)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_due_at",
					"dueAt must be an ISO-8601 timestamp with an explicit UTC offset");
		}

		loginmaster teamLead = resolveTaskTeamLead(req, project, assignee, companyEmployees);
		loginmaster reportingManager = resolveTaskReportingManager(req, assignee, teamLead, companyEmployees);
		loginmaster completionLead = teamLead;
		if (completionLead == null && isMdActor && project == null && completions.isEnabled()) {
			if (reportingManager != null && reportingManager.getLOGINID() != assignee.getLOGINID()) {
				completionLead = reportingManager;
			} else if (actor.getLOGINID() != assignee.getLOGINID()) {
				completionLead = actor;
			}
		}
		MobileSecondReviewerResolver.Resolution secondReviewer = null;
		loginmaster resolvedSecondReviewer = reportingManager;
		if (completions.isEnabled() && completionLead != null) {
			if (!isBlank(req.getManagerId()) && reportingManager != null
					&& reportingManager.getLOGINID() != completionLead.getLOGINID()
					&& reportingManager.getLOGINID() != assignee.getLOGINID()) {
				secondReviewer = MobileSecondReviewerResolver.Resolution.resolved(
						reportingManager.getLOGINID(),
						MobileSecondReviewerResolver.DecisionSource.EXPLICIT_REQUEST,
						Instant.now().toString());
			} else {
				secondReviewer = MobileSecondReviewerResolver.resolve(
						actor.getCOMPANY(),
						assignee,
						assignee.getLOGINID(),
						completionLead.getLOGINID(),
						project == null ? null : project.getSR_NO(),
						projectState,
						companyEmployees,
						Instant.now());
				resolvedSecondReviewer = secondReviewer.isResolved()
						? resolveEmployeeById(secondReviewer.managerId, companyEmployees, true)
						: null;
			}
		}

		Integer maxSrNo = (Integer) currentSession()
				.createQuery("SELECT MAX(SR_NO) FROM DaywiseTask")
				.uniqueResult();
		int nextSrNo = maxSrNo == null ? 1 : maxSrNo + 1;

		LocalDateTime now = LocalDateTime.now();
		DaywiseTask task = new DaywiseTask();
		task.setSR_NO(nextSrNo);
		task.setTask_ID((customer.isEmpty() ? "TASK" : customer) + "-" + nextSrNo);
		task.setPROJECT_ID(project == null ? null : project.getSR_NO());
		task.setCUSTOMERNAME(customer);
		task.setPRODUCTSUIT(productSuit);
		task.setPRODUCTTOOL(productTool);
		task.setFUNCTION_NAME(nonEmptyOrDefault(req.getFunctionName(),
				project == null ? "DEVELOPMENT" : nonEmptyOrDefault(project.getFUNCTION_NAME(), "DEVELOPMENT")));
		task.setMODULE_NAME(module);
		task.setSUB_MODULE_NAME(nonEmptyOrDefault(req.getSubModule(), "NA"));
		task.setDESCRIPTION(description.isEmpty() ? module : description);
		String projectResponsibility = (project != null && !isBlank(project.getRESPONSIBILITY())
				&& !"NA".equalsIgnoreCase(project.getRESPONSIBILITY().trim()))
				? project.getRESPONSIBILITY().trim()
				: "Developer";
		task.setRESPONSIBILITY(nonEmptyOrDefault(req.getResponsibility(), projectResponsibility));
		task.setPRIORITY(nonEmptyOrDefault(req.getPriority(), "Medium"));
		task.setWEIGHTAGE(nonEmptyOrDefault(req.getWeightage(), "0"));
		task.setASSIGNBY(requireFullname(user));
		task.setDEVELOPER_NAME(assignedTo);
		task.setTEAM_LEADER(teamLead == null ? "" : trimOrEmpty(teamLead.getFULL_NAME()));
		task.setMANAGER_NAME(resolvedSecondReviewer != null
				? trimOrEmpty(resolvedSecondReviewer.getFULL_NAME())
				: nonEmptyOrDefault(req.getManager(), ""));
		task.setTESTER_NAME(nonEmptyOrDefault(req.getTester(), ""));
		task.setSTART_DATE(trimOrEmpty(req.getStartDate()));
		task.setEND_DATE(dueAt);
		task.setREMARK(nonEmptyOrDefault(req.getRemark(), "NA"));
		task.setSTATUS("Pending");
		task.setAssign_date(now.format(PROGRESS_DATE_FORMAT));
		task.setAssign_time(now.format(ASSIGN_TIME_FORMAT));

		currentSession().save(task);
		LocalDateTime savedAt = LocalDateTime.now();
		MobileTaskApiState state = new MobileTaskApiState();
		state.setTaskSrNo(task.getSR_NO());
		state.setCompany(actor.getCOMPANY());
		state.setActorLoginId(actor.getLOGINID());
		state.setAssigneeLoginId(assignee.getLOGINID());
		state.setIdempotencyKey(key.isEmpty() ? null : key);
		state.setPayloadHash(key.isEmpty() ? null : payloadHash);
		state.setRevision(1L);
		state.setCreatedAt(savedAt);
		state.setUpdatedAt(savedAt);
		currentSession().save(state);
		currentSession().flush();
		Scope scope = null;
		if (completions.isEnabled() && completionLead != null && secondReviewer != null) {
			scope = completions.enroll(
					task.getSR_NO(),
					actor.getCOMPANY(),
					assignee.getLOGINID(),
					completionLead.getLOGINID(),
					secondReviewer.managerId,
					secondReviewer.source.name(),
					secondReviewer.resolvedAt,
					secondReviewer.unresolvedReason,
					actor.getLOGINID(),
					null);
		}
		return taskWithCompletion(task, scope, scope == null ? null : completions.actor(user), user);
	}

	public Map<String, Object> reassignTask(int taskId, String assignedTo, MobileUserClaims user) {
		return reassignTask(taskId, assignedTo, null, user, null);
	}

	public Map<String, Object> reassignTask(int taskId, String assignedTo, String assigneeId,
			MobileUserClaims user, Long expectedRevision) {
		DaywiseTask task = requireTaskForUpdate(taskId, user, expectedRevision);
		requireLegacyTask(taskId, "Update the enrollment before reassigning this task");
		if (!canManageTask(task, user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only the assigner, team leader, manager, or admin can reassign this task");
		}
		if (isClosed(task)) {
			throw new MobileApiException(HttpStatus.CONFLICT, "task_closed",
					"Closed tasks cannot be reassigned");
		}
		loginmaster target = resolveCompanyEmployee(
				!isBlank(assigneeId) ? assigneeId : assignedTo, user.getCompany(), true);
		if (target == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_assignee",
					"assigneeId or assignedTo must identify one active employee in the company");
		}
		loginmaster actor = requireActorAccount(user);
		DirectoryGraph graph = hierarchyResolver.buildGraph(actor.getCOMPANY(), companyDirectory(actor.getCOMPANY()));
		if (task.getPROJECT_ID() != null) {
			ProjectData project = requireEntity(currentSession(), ProjectData.class, task.getPROJECT_ID(), "Project not found");
			MobileProjectApiState projectState = currentSession().get(MobileProjectApiState.class, project.getSR_NO());
			Set<Integer> eligible = resolveEligibleProjectAssigneesWithFallback(actor, project, projectState, graph);
			if (!eligible.contains(target.getLOGINID())) {
				throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
						"Assignee is outside the eligible team for this project");
			}
		} else {
			Set<Integer> allowedScope = resolveAuthorizedStandaloneAssignees(actor, graph);
			if (!allowedScope.contains(target.getLOGINID())) {
				throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
						"Assignee is outside your authorized workflow scope");
			}
		}
		String previousAssignee = trimOrEmpty(task.getDEVELOPER_NAME());
		LocalDateTime now = LocalDateTime.now();
		task.setDEVELOPER_NAME(trimOrEmpty(target.getFULL_NAME()));
		task.setTaskUpdateDate(now.format(TASK_UPDATE_FORMAT));
		currentSession().update(task);
		String note = "Reassigned from " + previousAssignee + " to " + task.getDEVELOPER_NAME();
		currentSession().save(buildProgressEntry(task, requireFullname(user), now.format(PROGRESS_DATE_FORMAT),
				note.substring(0, Math.min(note.length(), 255)), task.getSTATUS()));
		bumpTaskRevision(task, user, target.getLOGINID());
		return taskWithCompletion(task, null, null, user);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> getDateRequests(MobileUserClaims user, String scope) {
		String normalizedScope = scope == null ? "all" : scope.trim().toLowerCase(Locale.ROOT);
		List<DaywiseTask> rows = filterTasksForCompany(currentSession().createQuery(
				"FROM DaywiseTask WHERE updateDate_Status = 'Pending for approval' ORDER BY SR_NO DESC",
				DaywiseTask.class).list(), user);
		if ("mine".equals(normalizedScope)) {
			loginmaster actor = requireActorAccount(user);
			rows.removeIf(task -> !isTaskAssignee(task, user)
					&& !(canManageTask(task, user) && matchesEmployeeName(task.getDateUpdateBy(), actor)));
		} else if ("review".equals(normalizedScope)) {
			rows.removeIf(task -> !canManageTask(task, user));
		} else {
			rows.removeIf(task -> !canAccessTask(task, user));
		}
		return toTaskMaps(rows, user);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getDateHistory(int taskId, MobileUserClaims user) {
		DaywiseTask task = requireAuthorizedTask(taskId, user);
		String taskKey = resolvedTaskKey(task);
		Query query = currentSession().createQuery(
				"FROM ReviseDateHistory WHERE TASK_ID = :taskKey OR TASK_ID = :srNo ORDER BY SR_NO DESC");
		query.setParameter("taskKey", taskKey);
		query.setParameter("srNo", String.valueOf(task.getSR_NO()));
		List<ReviseDateHistory> rows = query.list();

		List<Map<String, Object>> history = new ArrayList<>(rows.size());
		for (ReviseDateHistory r : rows) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("id", r.getSR_NO());
			item.put("taskId", nonEmptyOrDefault(r.getTASK_ID(), taskKey));
			item.put("oldStartDate", nonEmptyOrDefault(r.getSTART_DATE(), ""));
			item.put("revisedStartDate", nonEmptyOrDefault(r.getREVISE_START_DATE(), ""));
			item.put("oldEndDate", nonEmptyOrDefault(r.getEND_DATE(), ""));
			item.put("revisedEndDate", nonEmptyOrDefault(r.getREVISE_END_DATE(), ""));
			item.put("approvedDate", nonEmptyOrDefault(r.getAPPROVED_DATE(), ""));
			item.put("approvedBy", nonEmptyOrDefault(r.getAPPROVED_BY(), ""));
			item.put("reason", nonEmptyOrDefault(r.getREVISE_REASON(), ""));
			history.add(item);
		}

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("task", toTaskMap(task));
		response.put("history", history);
		return response;
	}

	public Map<String, Object> requestDateRevision(int taskId, MobileDateRequestDto req, MobileUserClaims user) {
		return requestDateRevision(taskId, req, user, req == null ? null : req.getRevision());
	}

	public Map<String, Object> requestDateRevision(int taskId, MobileDateRequestDto req,
			MobileUserClaims user, Long expectedRevision) {
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Date request payload is required");
		}
		String endDate = trimOrEmpty(req.getEndDate());
		String startDate = trimOrEmpty(req.getStartDate());
		String reason = trimOrEmpty(req.getReason());
		if (endDate.isEmpty() || reason.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"endDate and reason are required");
		}
		DaywiseTask task = requireTaskForUpdate(taskId, user, expectedRevision);
		if (!isTaskAssignee(task, user) && !canManageTask(task, user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only the assignee or a task manager can request a change of deadline");
		}
		if (task.getPROJECT_ID() != null && !isExplicitOffsetDateTime(endDate)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_due_at",
					"endDate must include an explicit UTC offset for project tasks");
		}
		if (isClosed(task)) {
			throw new MobileApiException(HttpStatus.CONFLICT, "task_completed",
					"Cannot revise dates on a completed task");
		}

		int count = 0;
		if (!isBlank(task.getUpdateDateCount())) {
			try {
				count = Integer.parseInt(task.getUpdateDateCount().trim());
			} catch (NumberFormatException ignored) {
				count = 0;
			}
		}
		count++;

		String nowStr = LocalDateTime.now().format(PROGRESS_DATE_FORMAT) + " "
				+ LocalDateTime.now().format(ASSIGN_TIME_FORMAT);
		task.setUpdateDateCount(String.valueOf(count));
		task.setUpdateStarts_Date(startDate.isEmpty() ? trimOrEmpty(task.getSTART_DATE()) : startDate);
		task.setUpdateEnd_Date(endDate);
		task.setUpdateDates_Reason(reason);
		task.setUpdateTimeDate(nowStr);
		task.setDateUpdateBy(requireFullname(user));
		task.setUpdateDate_Status("Pending for approval");
		currentSession().update(task);
		bumpTaskRevision(task, user, null);
		return toTaskMap(task);
	}

	public Map<String, Object> decideDateRevision(int taskId, MobileDateDecisionRequest req, MobileUserClaims user) {
		return decideDateRevision(taskId, req, user, req == null ? null : req.getRevision());
	}

	public Map<String, Object> decideDateRevision(int taskId, MobileDateDecisionRequest req,
			MobileUserClaims user, Long expectedRevision) {
		DaywiseTask task = requireTaskForUpdate(taskId, user, expectedRevision);
		if (!canManageTask(task, user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only a team leader, manager, assigner, or admin can review date requests");
		}
		if (!"Pending for approval".equalsIgnoreCase(trimOrEmpty(task.getUpdateDate_Status()))) {
			throw new MobileApiException(HttpStatus.CONFLICT, "no_pending_date_request",
					"Task does not have a pending date revision request");
		}
		if (isClosed(task)) {
			throw new MobileApiException(HttpStatus.CONFLICT, "task_closed", "This task is already closed");
		}
		String fullname = requireFullname(user);
		if (!hasCompanyWideProjectAccess(user.getRole()) && fullname.equals(task.getDateUpdateBy())) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Requester cannot approve their own date revision request");
		}

		String decision = (req == null || isBlank(req.getDecision()))
				? "approve"
				: req.getDecision().trim().toLowerCase(Locale.ROOT);
		if (!"approve".equals(decision) && !"reject".equals(decision)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}

		String nowStr = LocalDateTime.now().format(PROGRESS_DATE_FORMAT) + " "
				+ LocalDateTime.now().format(ASSIGN_TIME_FORMAT);

		if ("approve".equals(decision)) {
			String oldStart = trimOrEmpty(task.getSTART_DATE());
			String oldEnd = trimOrEmpty(task.getEND_DATE());
			String newStart = isBlank(task.getUpdateStarts_Date()) ? oldStart : task.getUpdateStarts_Date().trim();
			String newEnd = isBlank(task.getUpdateEnd_Date()) ? oldEnd : task.getUpdateEnd_Date().trim();
			if (task.getPROJECT_ID() != null && !isExplicitOffsetDateTime(newEnd)) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_due_at",
						"The proposed deadline must have an explicit UTC offset");
			}

			ReviseDateHistory history = new ReviseDateHistory();
			history.setTASK_ID(resolvedTaskKey(task));
			history.setSTART_DATE(oldStart);
			history.setREVISE_START_DATE(newStart);
			history.setEND_DATE(oldEnd);
			history.setREVISE_END_DATE(newEnd);
			history.setAPPROVED_DATE(nowStr);
			history.setAPPROVED_BY(fullname);
			history.setREVISE_REASON(nonEmptyOrDefault(task.getUpdateDates_Reason(), ""));
			currentSession().save(history);

			if (!newStart.isEmpty()) {
				task.setSTART_DATE(newStart);
			}
			if (!newEnd.isEmpty()) {
				task.setEND_DATE(newEnd);
			}
			task.setUpdateDate_Status("Date Approved");
		} else {
			String rejectReason = req == null ? "" : trimOrEmpty(req.getReason());
			if (!rejectReason.isEmpty()) {
				task.setUpdateDates_Reason(rejectReason);
			}
			task.setUpdateDate_Status("Date Rejected");
		}
		task.setTaskUpdateDate(LocalDateTime.now().format(TASK_UPDATE_FORMAT));
		currentSession().update(task);
		bumpTaskRevision(task, user, null);
		return toTaskMap(task);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getProjectDetail(int projectId, MobileUserClaims user) {
		ProjectData pd = requireEntity(currentSession(), ProjectData.class, projectId, "Project not found");
		ensureProjectAccess(pd, user);
		List<DaywiseTask> tasks = queryProjectTasks(pd, user);
		MobileProjectApiState projectState = currentSession().get(MobileProjectApiState.class, pd.getSR_NO());

		ProjectSummary summary = new ProjectSummary(
				nonEmptyOrDefault(pd.getCUSTOMERNAME(), "General"),
				nonEmptyOrDefault(pd.getPRODUCTSUIT(), "NA"),
				nonEmptyOrDefault(pd.getPRODUCTTOOL(), "NA"),
				pd.getFUNCTION_NAME());
		summary.attachProjectData(pd, projectState);
		for (DaywiseTask t : tasks) {
			summary.recordTask(t);
		}
		Map<String, Object> detail = summary.toMap();
		loginmaster actor = requireActorAccount(user);
		DirectoryGraph graph = hierarchyResolver.buildGraph(
				actor.getCOMPANY(), companyDirectory(actor.getCOMPANY()));
		detail.put("staffing", buildProjectStaffing(pd, projectState, user, actor, graph));
		detail.put("tasks", toTaskMaps(tasks, user));
		return detail;
	}

	private void ensureProjectAccess(ProjectData project, MobileUserClaims user) {
		if (!canReadProject(project, user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Project access is limited to the authenticated company and its project members");
		}
	}

	private void requireProjectAssignmentAccess(ProjectData project, MobileUserClaims user) {
		if (!projectBelongsToCompany(project, user.getCompany())) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Assignment requires management access to this project");
		}
		MobileProjectApiState state = currentSession().get(MobileProjectApiState.class, project.getSR_NO());
		if (state != null) {
			loginmaster actor = requireActorAccount(user);
			if (canAssignProjectTasks(project, state, user, actor)
					|| MobileRoleGuard.hasPermission(user, "tasks.assign")) {
				return;
			}
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Assignment requires management access to this project");
		}
		requireProjectCreator(user, "tasks.assign");
		if (!hasFullProjectAccess(project, user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Assignment requires management access to this project");
		}
	}

	private Set<Integer> resolveAuthorizedStandaloneAssignees(loginmaster actor, DirectoryGraph graph) {
		return resolveStandaloneDirectoryScope(actor, graph).memberIds;
	}

	private ScopeResult resolveStandaloneDirectoryScope(loginmaster actor, DirectoryGraph graph) {
		String role = trimOrEmpty(actor.getROLE_TYPE());
		ScopeResult resolved = hierarchyResolver.resolveDirectoryScope(
				actor, graph, loadCompanyProjects(actor.getCOMPANY()), loadProjectAssigneesByProject(actor.getCOMPANY()));
		if ("MD".equalsIgnoreCase(role)) {
			return resolved;
		}
		TreeSet<Integer> allowed = new TreeSet<>(resolved.memberIds);
		boolean managerOrLead = "Project Manager".equalsIgnoreCase(role)
				|| "Project_Manager".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role)
				|| "Team Lead".equalsIgnoreCase(role);
		if (managerOrLead && graph.collectSubtree(actor.getLOGINID()).isEmpty()) {
			for (Integer id : graph.activeById.keySet()) {
				if (graph.managerById.get(id) == null) {
					allowed.add(id);
				}
			}
		}
		return new ScopeResult(
				resolved.scope,
				allowed,
				resolved.contextualAncestorIds,
				resolved.parentById,
				resolved.visibleTaskAssigneeIds);
	}

	@SuppressWarnings("unchecked")
	private Map<Integer, Set<Integer>> loadProjectAssigneesByProject(String company) {
		List<Object[]> rows = currentSession().createQuery(
				"SELECT t.PROJECT_ID, s.assigneeLoginId FROM DaywiseTask t, MobileTaskApiState s "
						+ "WHERE t.SR_NO = s.taskSrNo AND t.PROJECT_ID IS NOT NULL "
						+ "AND LOWER(s.company) = LOWER(:company) AND s.assigneeLoginId IS NOT NULL")
				.setParameter("company", trimOrEmpty(company))
				.list();
		Map<Integer, Set<Integer>> map = new HashMap<>();
		for (Object[] row : rows) {
			Integer projectId = (Integer) row[0];
			Integer assigneeId = (Integer) row[1];
			if (projectId != null && assigneeId != null) {
				map.computeIfAbsent(projectId, k -> new java.util.HashSet<>()).add(assigneeId);
			}
		}
		return map;
	}

	public Map<String, Object> deleteProject(int projectId, MobileUserClaims user) {
		ProjectData pd = currentSession().get(ProjectData.class, projectId, LockMode.PESSIMISTIC_WRITE);
		if (pd == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "not_found", "Project not found");
		}
		if (!projectBelongsToCompany(pd, user.getCompany())) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", "Project is outside the authenticated company");
		}
		MobileProjectApiState state = currentSession().get(MobileProjectApiState.class, projectId);
		boolean administrator = hasCompanyWideProjectAccess(user.getRole());
		boolean projectManager = state != null
				&& state.getProjectManagerLoginId() == requireActorAccount(user).getLOGINID();
		if (!administrator && !projectManager) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only Admin, MD, or the assigned project manager can delete this project");
		}
		long taskCount = currentSession().createQuery(
				"SELECT COUNT(SR_NO) FROM DaywiseTask WHERE PROJECT_ID = :projectId", Long.class)
				.setParameter("projectId", projectId).uniqueResult();
		if (taskCount > 0) {
			throw new MobileApiException(HttpStatus.CONFLICT, "project_has_tasks",
					"Delete or unlink the project tasks before deleting this project");
		}
		if (state != null) currentSession().delete(state);
		currentSession().delete(pd);
		return deletedId(projectId);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listProjectCatalog(String productSuit, String securitySolution) {
		StringBuilder hql = new StringBuilder("FROM ProjectNameMaster WHERE 1=1 ");
		if (!isBlank(productSuit)) {
			hql.append("AND PRODUCT_SUIT = :suite ");
		}
		if (!isBlank(securitySolution)) {
			hql.append("AND SECURITY_SOLTION = :solution ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!isBlank(productSuit)) {
			query.setParameter("suite", productSuit.trim());
		}
		if (!isBlank(securitySolution)) {
			query.setParameter("solution", securitySolution.trim());
		}
		List<ProjectNameMaster> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (ProjectNameMaster row : rows) {
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("id", row.getSR_NO());
			map.put("productSuit", nonEmptyOrDefault(row.getPRODUCT_SUIT(), "NA"));
			map.put("securitySolution", nonEmptyOrDefault(row.getSECURITY_SOLTION(), "NA"));
			map.put("projectName", nonEmptyOrDefault(row.getPROJECT_NAME(), "NA"));
			out.add(map);
		}
		return out;
	}

	public Map<String, Object> createProjectCatalog(Map<String, Object> body, MobileUserClaims user) {
		if (!isPrivilegedRole(user.getRole()) && !"Implementor".equalsIgnoreCase(trimOrEmpty(user.getRole()))) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only Admin, MD, Head_Projects, or Implementor can add project catalog items");
		}
		String productSuit = reqField(body, "productSuit");
		String securitySolution = reqField(body, "securitySolution");
		String projectName = reqField(body, "projectName");

		Query dup = currentSession().createQuery(
				"FROM ProjectNameMaster WHERE PRODUCT_SUIT = :suite AND SECURITY_SOLTION = :sol AND PROJECT_NAME = :name");
		dup.setParameter("suite", productSuit);
		dup.setParameter("sol", securitySolution);
		dup.setParameter("name", projectName);
		dup.setMaxResults(1);
		if (!dup.list().isEmpty()) {
			throw new MobileApiException(HttpStatus.CONFLICT, "duplicate_record",
					"Project catalog entry already exists");
		}

		int id = nextId(currentSession(), "ProjectNameMaster", "SR_NO");
		ProjectNameMaster item = new ProjectNameMaster();
		item.setSR_NO(id);
		item.setPRODUCT_SUIT(productSuit);
		item.setSECURITY_SOLTION(securitySolution);
		item.setPROJECT_NAME(projectName);
		currentSession().save(item);

		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", item.getSR_NO());
		map.put("productSuit", item.getPRODUCT_SUIT());
		map.put("securitySolution", item.getSECURITY_SOLTION());
		map.put("projectName", item.getPROJECT_NAME());
		return map;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listTeams(String productSuit, String solution) {
		StringBuilder hql = new StringBuilder("FROM TEAM_MASTER WHERE 1=1 ");
		if (!isBlank(productSuit)) {
			hql.append("AND PRODUCT_SUIT = :suite ");
		}
		if (!isBlank(solution)) {
			hql.append("AND SOLUTION = :sol ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!isBlank(productSuit)) {
			query.setParameter("suite", productSuit.trim());
		}
		if (!isBlank(solution)) {
			query.setParameter("sol", solution.trim());
		}
		List<TEAM_MASTER> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (TEAM_MASTER tm : rows) {
			out.add(toTeamMap(tm));
		}
		return out;
	}

	public Map<String, Object> createTeam(Map<String, Object> body, MobileUserClaims user) {
		if (!isPrivilegedRole(user.getRole()) && !"Implementor".equalsIgnoreCase(trimOrEmpty(user.getRole()))) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only Admin, MD, Head_Projects, or Implementor can configure PMS teams");
		}
		String productSuit = reqField(body, "productSuit");
		String solution = reqField(body, "solution");
		String functionalHead = reqField(body, "functionalHead");
		String teamLeader = reqField(body, "teamLeader");

		TEAM_MASTER tm = new TEAM_MASTER();
		tm.setSR_NO(nextId(currentSession(), "TEAM_MASTER", "SR_NO"));
		tm.setPRODUCT_SUIT(productSuit);
		tm.setSOLUTION(solution);
		tm.setF_HEAD(functionalHead);
		tm.setAM_DM(optField(body, "amDm", functionalHead));
		tm.setTEAM_LEADER(teamLeader);
		tm.setPHASE(optField(body, "phase", "Implementation"));
		tm.setSOL_ID(optField(body, "solutionId", "NA"));
		currentSession().save(tm);
		return toTeamMap(tm);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listMainTasks(String tNo, MobileUserClaims user) {
		String fullname = requireFullname(user);
		StringBuilder hql = new StringBuilder("FROM MainTaskDetails WHERE 1=1 ");
		if (!isBlank(tNo)) {
			hql.append("AND T_NO = :tNo ");
		}
		if (!isPrivilegedRole(user.getRole()) && !"Implementor".equalsIgnoreCase(trimOrEmpty(user.getRole()))) {
			hql.append("AND (DEVELOPER_NAME = :fullname OR TEAM_LEADER = :fullname OR MANAGER_NAME = :fullname) ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!isBlank(tNo)) {
			query.setParameter("tNo", tNo.trim());
		}
		if (hql.indexOf(":fullname") >= 0) {
			query.setParameter("fullname", fullname);
		}
		List<MainTaskDetails> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (MainTaskDetails mt : rows) {
			out.add(toMainTaskMap(mt));
		}
		return out;
	}

	public Map<String, Object> createMainTask(Map<String, Object> body, MobileUserClaims user) {
		MainTaskDetails mt = new MainTaskDetails();
		mt.setSR_NO(nextId(currentSession(), "MainTaskDetails", "SR_NO"));
		mt.setT_NO(optField(body, "tNo", "MT-" + System.currentTimeMillis()));
		mt.setFUNCTION_NAME(reqField(body, "functionName"));
		mt.setMODULE_NAME(reqField(body, "moduleName"));
		mt.setRESPONSIBILITY(optField(body, "responsibility", "Developer"));
		mt.setMANAGER_NAME(optField(body, "managerName", requireFullname(user)));
		mt.setTEAM_LEADER(optField(body, "teamLeader", requireFullname(user)));
		mt.setDEVELOPER_NAME(optField(body, "developerName", requireFullname(user)));
		mt.setSTART_DATE(optField(body, "startDate", ""));
		mt.setEND_DATE(optField(body, "endDate", ""));
		mt.setREMARK(optField(body, "remark", "NA"));
		mt.setDESCRIPTION(optField(body, "description", mt.getMODULE_NAME()));
		mt.setSTATUS(optField(body, "status", "Pending"));
		currentSession().save(mt);
		return toMainTaskMap(mt);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listTimesheets(
			MobileUserClaims user, String scope, String date, String taskId) {
		String fullname = requireFullname(user);
		boolean privileged = isPrivilegedRole(user.getRole()) || "HR".equalsIgnoreCase(trimOrEmpty(user.getRole()));
		String normalizedScope = isBlank(scope) ? "mine" : scope.trim().toLowerCase(Locale.ROOT);

		StringBuilder hql = new StringBuilder("FROM Update_Todays_Progress WHERE 1=1 ");
		if ("mine".equals(normalizedScope) || !privileged) {
			hql.append("AND FULL_NAME = :fullname ");
		}
		if (!isBlank(date)) {
			hql.append("AND DATE = :date ");
		}
		if (!isBlank(taskId)) {
			hql.append("AND TASK_ID = :taskId ");
		}
		hql.append("ORDER BY SR_NO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (hql.indexOf(":fullname") >= 0) {
			query.setParameter("fullname", fullname);
		}
		if (!isBlank(date)) {
			query.setParameter("date", date.trim());
		}
		if (!isBlank(taskId)) {
			query.setParameter("taskId", taskId.trim());
		}
		query.setMaxResults(100);
		List<Update_Todays_Progress> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (Update_Todays_Progress row : rows) {
			out.add(toWorkLogMap(row));
		}
		return out;
	}

	public Map<String, Object> submitTimesheet(Map<String, Object> body, MobileUserClaims user) {
		String progress = reqField(body, "progress");
		String taskId = optField(body, "taskId", "GENERAL");
		String date = optField(body, "date", LocalDateTime.now().format(PROGRESS_DATE_FORMAT));

		Update_Todays_Progress log = new Update_Todays_Progress();
		log.setTASK_ID(taskId);
		log.setFUNCTION_NAME(optField(body, "functionName", "General"));
		log.setMODULE_NAME(optField(body, "moduleName", "General"));
		log.setCUSTOMER_NAME(optField(body, "customerName", "NA"));
		log.setPRODUCT_NAME(optField(body, "productSuite", "NA"));
		log.setPRODUCT_SUITE(optField(body, "productTool", "NA"));
		log.setTASK_DESC(optField(body, "taskDesc", progress));
		log.setDATE(date);
		log.setTODAYS_PROGRESS(progress);
		log.setFULL_NAME(requireFullname(user));
		log.setTASK_TYPE(optField(body, "taskType", "General"));
		log.setSTATUS(optField(body, "status", "In Progress"));
		currentSession().save(log);
		return toWorkLogMap(log);
	}

	public Map<String, Object> updateTaskStatus(int taskId, Map<String, Object> body, MobileUserClaims user) {
		return updateTaskStatus(taskId, body, user, null);
	}

	public Map<String, Object> updateTaskStatus(int taskId, Map<String, Object> body,
			MobileUserClaims user, Long expectedRevision) {
		String newStatus = reqField(body, "status");
		DaywiseTask task = requireTaskForUpdate(taskId, user, expectedRevision);
		requireLegacyTask(taskId, "Use the completion workflow to change this task status");
		String fullname = requireFullname(user);
		if (!canManageTask(task, user)
				&& !isTaskAssignee(task, user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You cannot update the status of this task");
		}
		LocalDateTime now = LocalDateTime.now();
		task.setSTATUS(newStatus);
		String remark = optField(body, "remark", "");
		if (!remark.isEmpty()) {
			task.setREMARK(remark);
		}
		task.setTaskUpdateDate(now.format(TASK_UPDATE_FORMAT));
		currentSession().update(task);

		String note = remark.isEmpty() ? ("Status changed to " + newStatus) : remark;
		currentSession().save(buildProgressEntry(task, fullname, now.format(PROGRESS_DATE_FORMAT), note, newStatus));
		bumpTaskRevision(task, user, null);
		return toTaskMap(task);
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> bulkRequestDateRevision(Map<String, Object> body, MobileUserClaims user) {
		List<Integer> taskIds = extractIntIds(body == null ? null : body.get("taskIds"));
		String startDate = optField(body, "startDate", "");
		String endDate = reqField(body, "endDate");
		String reason = reqField(body, "reason");
		List<Map<String, Object>> updated = new ArrayList<>();
		MobileDateRequestDto dto = new MobileDateRequestDto();
		dto.setStartDate(startDate);
		dto.setEndDate(endDate);
		dto.setReason(reason);
		for (Integer id : taskIds) {
			updated.add(requestDateRevision(id, dto, user));
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("updatedCount", updated.size());
		result.put("tasks", updated);
		return result;
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> bulkDecideDateRevision(Map<String, Object> body, MobileUserClaims user) {
		List<Integer> taskIds = extractIntIds(body == null ? null : body.get("taskIds"));
		String decision = optField(body, "decision", "approve");
		String reason = optField(body, "reason", "");
		List<Map<String, Object>> updated = new ArrayList<>();
		MobileDateDecisionRequest dto = new MobileDateDecisionRequest();
		dto.setDecision(decision);
		dto.setReason(reason);
		for (Integer id : taskIds) {
			updated.add(decideDateRevision(id, dto, user));
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("updatedCount", updated.size());
		result.put("tasks", updated);
		return result;
	}

	public Map<String, Object> deleteTask(int taskId, MobileUserClaims user) {
		DaywiseTask task = requireTaskForUpdate(taskId, user, null);
		requireLegacyTask(taskId, "A task enrolled in completion approval cannot be deleted");
		if (!canManageTask(task, user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only a manager, team leader, assigner, or admin can delete tasks");
		}
		MobileTaskApiState apiState = currentSession().get(MobileTaskApiState.class, taskId);
		if (apiState != null) currentSession().delete(apiState);
		currentSession().delete(task);
		return deletedId(taskId);
	}

	private static List<Integer> extractIntIds(Object rawIds) {
		if (!(rawIds instanceof List<?>)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"taskIds list is required");
		}
		List<?> rawList = (List<?>) rawIds;
		if (rawList.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"taskIds list cannot be empty");
		}
		List<Integer> ids = new ArrayList<>(rawList.size());
		for (Object item : rawList) {
			if (item instanceof Number) {
				ids.add(((Number) item).intValue());
			} else if (item != null) {
				try {
					ids.add(Integer.parseInt(item.toString().trim()));
				} catch (NumberFormatException ex) {
					throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
							"All taskIds must be integers");
				}
			}
		}
		return ids;
	}

	private static Map<String, Object> toTeamMap(TEAM_MASTER tm) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", tm.getSR_NO());
		map.put("productSuit", nonEmptyOrDefault(tm.getPRODUCT_SUIT(), "NA"));
		map.put("solution", nonEmptyOrDefault(tm.getSOLUTION(), "NA"));
		map.put("functionalHead", nonEmptyOrDefault(tm.getF_HEAD(), "NA"));
		map.put("amDm", nonEmptyOrDefault(tm.getAM_DM(), "NA"));
		map.put("teamLeader", nonEmptyOrDefault(tm.getTEAM_LEADER(), "NA"));
		map.put("phase", nonEmptyOrDefault(tm.getPHASE(), "NA"));
		map.put("solutionId", nonEmptyOrDefault(tm.getSOL_ID(), "NA"));
		return map;
	}

	private static Map<String, Object> toMainTaskMap(MainTaskDetails mt) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", mt.getSR_NO());
		map.put("tNo", nonEmptyOrDefault(mt.getT_NO(), "NA"));
		map.put("functionName", nonEmptyOrDefault(mt.getFUNCTION_NAME(), "NA"));
		map.put("moduleName", nonEmptyOrDefault(mt.getMODULE_NAME(), "NA"));
		map.put("responsibility", nonEmptyOrDefault(mt.getRESPONSIBILITY(), "NA"));
		map.put("managerName", nonEmptyOrDefault(mt.getMANAGER_NAME(), "NA"));
		map.put("teamLeader", nonEmptyOrDefault(mt.getTEAM_LEADER(), "NA"));
		map.put("developerName", nonEmptyOrDefault(mt.getDEVELOPER_NAME(), "NA"));
		map.put("startDate", nonEmptyOrDefault(mt.getSTART_DATE(), ""));
		map.put("endDate", nonEmptyOrDefault(mt.getEND_DATE(), ""));
		map.put("status", nonEmptyOrDefault(mt.getSTATUS(), "NA"));
		map.put("remark", nonEmptyOrDefault(mt.getREMARK(), ""));
		map.put("description", nonEmptyOrDefault(mt.getDESCRIPTION(), ""));
		return map;
	}

	private void requireProjectCreator(MobileUserClaims user, String permission) {
		String role = trimOrEmpty(user.getRole());
		if ("Admin".equalsIgnoreCase(role) || "MD".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role) || "Project Manager".equalsIgnoreCase(role)
				|| "Project_Manager".equalsIgnoreCase(role)
				|| MobileRoleGuard.hasPermission(user, permission)) {
			return;
		}
		throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
				"Project Manager or an explicitly delegated project creator is required");
	}

	private loginmaster requireActorAccount(MobileUserClaims user) {
		return requireActorAccount(user, false);
	}

	private loginmaster requireActorAccount(MobileUserClaims user, boolean lockForIdempotency) {
		String username = trimOrEmpty(user.getUsername());
		String company = trimOrEmpty(user.getCompany());
		if (username.isEmpty() || company.isEmpty()) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "unauthorized",
					"Authenticated account is missing its username or company");
		}
		org.hibernate.query.Query<loginmaster> query = currentSession().createQuery(
				"FROM loginmaster WHERE USERNAME = :username AND COMPANY = :company", loginmaster.class)
				.setParameter("username", username).setParameter("company", company);
		if (lockForIdempotency) {
			query.setLockMode(javax.persistence.LockModeType.PESSIMISTIC_WRITE);
		}
		List<loginmaster> accounts = query.list();
		if (accounts.size() != 1 || !isActiveEmployee(accounts.get(0))) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "account_unresolved",
					"Authenticated employee account could not be resolved uniquely");
		}
		return accounts.get(0);
	}

	private loginmaster resolveTaskTeamLead(MobileCreateTaskRequest req, ProjectData project,
			loginmaster assignee, List<loginmaster> companyEmployees) {
		loginmaster teamLead = null;
		if (!isBlank(req.getTeamLeadId())) {
			teamLead = resolveEmployeeById(req.getTeamLeadId(), companyEmployees, true);
			if (teamLead == null) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_team_lead",
						"teamLeadId must identify one active employee in the company");
			}
		} else if (project != null) {
			MobileProjectApiState projectState = currentSession().get(MobileProjectApiState.class, project.getSR_NO());
			if (projectState != null && projectState.getTeamLeadLoginId() != null) {
				teamLead = resolveEmployeeById(projectState.getTeamLeadLoginId(), companyEmployees, true);
				if (teamLead == null) {
					throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_team_lead",
							"Configured project Team Lead is missing or inactive in the company");
				}
			}
		}
		if (teamLead == null && !isBlank(req.getTeamLeader())
				&& !"NA".equalsIgnoreCase(req.getTeamLeader().trim())) {
			if (completions.isEnabled()) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_team_lead",
						"teamLeadId is required; reviewers cannot be resolved by display name");
			}
			teamLead = resolveEmployeeByIdentifier(req.getTeamLeader(), companyEmployees, true);
			if (teamLead == null) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_team_lead",
						"teamLeader must identify one active employee in the company");
			}
		}
		if (teamLead == null && project != null && completions.isEnabled()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_team_lead",
					"teamLeadId or a configured project Team Lead is required for task assignment");
		}
		if (teamLead != null && teamLead.getLOGINID() == assignee.getLOGINID()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_team_lead",
					"Team Lead must be different from the assigned developer");
		}
		return teamLead;
	}

	private loginmaster resolveTaskReportingManager(MobileCreateTaskRequest req, loginmaster assignee,
			loginmaster teamLead, List<loginmaster> companyEmployees) {
		if (!isBlank(req.getManagerId())) {
			loginmaster explicit = resolveEmployeeById(req.getManagerId(), companyEmployees, true);
			if (explicit == null) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_manager",
						"managerId must identify one active employee in the company");
			}
			if (explicit.getLOGINID() == assignee.getLOGINID()
					|| (teamLead != null && explicit.getLOGINID() == teamLead.getLOGINID())) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_manager",
						"Reporting Manager must be different from the assignee and Team Lead");
			}
			return explicit;
		}
		return MobileReportingLine.resolveManager(assignee, companyEmployees);
	}

	@SuppressWarnings("unchecked")
	private List<loginmaster> companyDirectory(String company) {
		String companyName = trimOrEmpty(company);
		if (companyName.isEmpty()) return List.of();
		return currentSession().createQuery(
				"FROM loginmaster WHERE COMPANY = :company", loginmaster.class)
				.setParameter("company", companyName).list();
	}

	private loginmaster resolveCompanyEmployee(String identifier, String company, boolean activeOnly) {
		String id = trimOrEmpty(identifier);
		String companyName = trimOrEmpty(company);
		if (id.isEmpty() || companyName.isEmpty()) return null;
		return resolveEmployeeByIdentifier(id, companyDirectory(companyName), activeOnly);
	}

	private static loginmaster resolveEmployeeById(String rawId, List<loginmaster> employees, boolean activeOnly) {
		String trimmed = trimOrEmpty(rawId);
		if (trimmed.isEmpty()) return null;
		try {
			int loginId = Integer.parseInt(trimmed);
			return loginId > 0 ? resolveEmployeeById(loginId, employees, activeOnly) : null;
		} catch (NumberFormatException ignored) {
			return null;
		}
	}

	private static loginmaster resolveEmployeeById(int loginId, List<loginmaster> employees, boolean activeOnly) {
		for (loginmaster employee : employees) {
			if (employee.getLOGINID() == loginId && (!activeOnly || isActiveEmployee(employee))) {
				return employee;
			}
		}
		return null;
	}

	private static loginmaster resolveEmployeeByIdentifier(String identifier, List<loginmaster> employees, boolean activeOnly) {
		String id = trimOrEmpty(identifier);
		if (id.isEmpty()) return null;
		loginmaster byId = resolveEmployeeById(id, employees, activeOnly);
		if (byId != null) return byId;
		List<loginmaster> matches = new ArrayList<>();
		for (loginmaster employee : employees) {
			if (activeOnly && !isActiveEmployee(employee)) continue;
			if (id.equalsIgnoreCase(trimOrEmpty(employee.getUSERNAME()))
					|| id.equalsIgnoreCase(trimOrEmpty(employee.getFULL_NAME()))) {
				matches.add(employee);
			}
		}
		return matches.size() == 1 ? matches.get(0) : null;
	}

	private static boolean isActiveEmployee(loginmaster employee) {
		return MobileReportingLine.isActive(employee);
	}

	private boolean taskBelongsToCompany(DaywiseTask task, String company) {
		String scope = trimOrEmpty(company);
		if (scope.isEmpty()) return false;
		MobileTaskApiState state = currentSession().get(MobileTaskApiState.class, task.getSR_NO());
		if (state != null) return scope.equalsIgnoreCase(trimOrEmpty(state.getCompany()));
		Scope completionScope = completions.scope(task.getSR_NO(), false);
		if (completionScope != null) return scope.equalsIgnoreCase(trimOrEmpty(completionScope.company));
		ProjectData project = resolveProject(task);
		if (project != null) {
			return projectBelongsToCompany(project, scope);
		}
		String assigneeCompany = companyForUniqueEmployeeName(task.getDEVELOPER_NAME());
		String assignerCompany = companyForUniqueEmployeeName(task.getASSIGNBY());
		if (!assigneeCompany.isEmpty() && !assignerCompany.isEmpty()
				&& !assigneeCompany.equalsIgnoreCase(assignerCompany)) return false;
		return scope.equalsIgnoreCase(assigneeCompany) || scope.equalsIgnoreCase(assignerCompany);
	}

	@SuppressWarnings("unchecked")
	private String companyForUniqueEmployeeName(String fullName) {
		String name = trimOrEmpty(fullName);
		if (name.isEmpty()) return "";
		List<loginmaster> matches = currentSession().createQuery(
				"FROM loginmaster WHERE LOWER(TRIM(FULL_NAME)) = :name")
				.setParameter("name", name.toLowerCase(Locale.ROOT)).setMaxResults(2).list();
		return matches.size() == 1 ? trimOrEmpty(matches.get(0).getCOMPANY()) : "";
	}

	private List<DaywiseTask> filterTasksForCompany(List<DaywiseTask> tasks, MobileUserClaims user) {
		List<DaywiseTask> filtered = new ArrayList<>();
		for (DaywiseTask task : tasks) {
			if (taskBelongsToCompany(task, user.getCompany())) filtered.add(task);
		}
		return filtered;
	}

	private boolean taskBelongsToCompany(DaywiseTask task, MobileUserClaims user) {
		return taskBelongsToCompany(task, user.getCompany());
	}

	private boolean projectBelongsToCompany(ProjectData project, String company) {
		if (isBlank(company)) return false;
		MobileProjectApiState state = currentSession().get(MobileProjectApiState.class, project.getSR_NO());
		if (state != null) return trimOrEmpty(state.getCompany()).equalsIgnoreCase(trimOrEmpty(company));
		return companyForUniqueEmployeeName(project.getSUBMITTEDBY()).equalsIgnoreCase(company.trim());
	}

	private boolean canReadProject(ProjectData project, MobileUserClaims user) {
		if (!projectBelongsToCompany(project, user.getCompany())) return false;
		if (hasFullProjectAccess(project, user)) return true;
		return !queryProjectTasks(project, user, null, 1).isEmpty();
	}

	private boolean hasFullProjectAccess(ProjectData project, MobileUserClaims user) {
		if (hasCompanyWideProjectAccess(user.getRole())) return true;
		MobileProjectApiState state = currentSession().get(MobileProjectApiState.class, project.getSR_NO());
		loginmaster actor = requireActorAccount(user);
		if (state == null) return matchesEmployeeName(project.getSUBMITTEDBY(), actor);
		return state.getProjectManagerLoginId() == actor.getLOGINID()
				|| (state.getTeamLeadLoginId() != null && state.getTeamLeadLoginId() == actor.getLOGINID());
	}

	private void assertTaskRevision(DaywiseTask task, Long expectedRevision) {
		if (expectedRevision != null && expectedRevision.longValue() != currentTaskRevision(task)) {
			throw new MobileApiException(HttpStatus.CONFLICT, "stale_task_revision",
					"Task changed since this revision was read; reload the task and retry");
		}
	}

	private long currentTaskRevision(DaywiseTask task) {
		MobileTaskApiState state = currentSession().get(MobileTaskApiState.class, task.getSR_NO());
		return state == null || state.getRevision() < 1L ? 1L : state.getRevision();
	}

	private void bumpTaskRevision(DaywiseTask task, MobileUserClaims user, Integer assigneeLoginId) {
		MobileTaskApiState state = currentSession().get(MobileTaskApiState.class, task.getSR_NO());
		LocalDateTime now = LocalDateTime.now();
		if (state == null) {
			loginmaster actor = requireActorAccount(user);
			state = new MobileTaskApiState();
			state.setTaskSrNo(task.getSR_NO());
			state.setCompany(actor.getCOMPANY());
			Integer assignedById = uniqueLoginIdForFullName(task.getASSIGNBY(), actor.getCOMPANY());
			state.setActorLoginId(assignedById == null ? 0 : assignedById);
			state.setAssigneeLoginId(assigneeLoginId == null
					? uniqueLoginIdForFullName(task.getDEVELOPER_NAME(), actor.getCOMPANY()) : assigneeLoginId);
			state.setRevision(1L);
			state.setCreatedAt(now);
			state.setUpdatedAt(now);
			currentSession().save(state);
		}
		if (assigneeLoginId != null) state.setAssigneeLoginId(assigneeLoginId);
		state.setRevision(state.getRevision() + 1L);
		state.setUpdatedAt(now);
		currentSession().update(state);
	}

	private Integer uniqueLoginIdForFullName(String fullName) {
		return uniqueLoginIdForFullName(fullName, null);
	}

	@SuppressWarnings("unchecked")
	private Integer uniqueLoginIdForFullName(String fullName, String company) {
		String name = trimOrEmpty(fullName);
		if (name.isEmpty()) return null;
		String hql = "FROM loginmaster WHERE LOWER(TRIM(FULL_NAME)) = :name";
		if (!isBlank(company)) hql += " AND COMPANY = :company";
		Query query = currentSession().createQuery(hql).setParameter("name", name.toLowerCase(Locale.ROOT));
		if (!isBlank(company)) query.setParameter("company", company.trim());
		List<loginmaster> rows = query.setMaxResults(2).list();
		return rows.size() == 1 ? rows.get(0).getLOGINID() : null;
	}

	private static String taskPayloadHash(MobileCreateTaskRequest req) {
		String[] values = { String.valueOf(req.getProjectId()), req.getAssigneeId(), req.getAssignedTo(),
			req.getCustomer(), req.getProductSuit(), req.getProductTool(), req.getFunctionName(), req.getModule(), req.getTitle(),
			req.getSubModule(), req.getDescription(), req.getResponsibility(), req.getPriority(), req.getWeightage(),
			req.getTeamLeadId(), req.getTeamLeader(), req.getManagerId(), req.getManager(), req.getTester(),
			req.getStartDate(), req.getEndDate(), req.getDueAt(), req.getRemark() };
		StringBuilder payload = new StringBuilder();
		for (String value : values) payload.append(value == null ? "" : value.trim()).append('\u001f');
		return sha256(payload.toString());
	}

	private static boolean isExplicitOffsetDateTime(String value) {
		try { OffsetDateTime.parse(value); return true; }
		catch (DateTimeParseException ignored) { }
		try { Instant.parse(value); return true; }
		catch (DateTimeParseException ignored) { return false; }
	}

	private static String normalizedDueAt(String value) {
		String raw = trimOrEmpty(value);
		if (raw.isEmpty()) return null;
		try { return OffsetDateTime.parse(raw).toInstant().toString(); }
		catch (DateTimeParseException ignored) { }
		try { return Instant.parse(raw).toString(); }
		catch (DateTimeParseException ignored) { return null; }
	}

	private static Instant parseDueInstant(String value) {
		String normalized = normalizedDueAt(value);
		if (normalized == null) return null;
		try { return Instant.parse(normalized); }
		catch (DateTimeParseException ignored) { return null; }
	}

	private static String normalizedLifecycleStatus(String status) {
		String value = trimOrEmpty(status).toLowerCase(Locale.ROOT);
		if ("completed".equals(value)) return "COMPLETED";
		if ("cancelled".equals(value) || "canceled".equals(value)) return "CANCELLED";
		if (value.contains("blocked")) return "BLOCKED";
		return "OPEN";
	}

	private static boolean isClosed(DaywiseTask task) {
		String status = normalizedLifecycleStatus(task.getSTATUS());
		return "COMPLETED".equals(status) || "CANCELLED".equals(status);
	}

	private static String sha256(String value) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
			StringBuilder result = new StringBuilder(64);
			for (byte b : hash) result.append(String.format("%02x", b));
			return result.toString();
		} catch (Exception ex) {
			throw new IllegalStateException("SHA-256 is unavailable", ex);
		}
	}

	private boolean canManageTask(DaywiseTask task, MobileUserClaims user) {
		if (hasCompanyWideProjectAccess(user.getRole())) {
			return true;
		}
		loginmaster actor = requireActorAccount(user);
		MobileTaskApiState taskState = currentSession().get(MobileTaskApiState.class, task.getSR_NO());
		if (task.getPROJECT_ID() != null) {
			MobileProjectApiState projectState = currentSession().get(MobileProjectApiState.class, task.getPROJECT_ID());
			if (projectState != null) {
				return projectState.getProjectManagerLoginId() == actor.getLOGINID()
						|| Integer.valueOf(actor.getLOGINID()).equals(projectState.getTeamLeadLoginId());
			}
		}
		return (taskState == null ? matchesEmployeeName(task.getASSIGNBY(), actor)
				: taskState.getActorLoginId() == actor.getLOGINID())
				|| matchesEmployeeName(task.getTEAM_LEADER(), actor)
				|| matchesEmployeeName(task.getMANAGER_NAME(), actor);
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	private DaywiseTask requireAuthorizedTask(int taskId, MobileUserClaims user) {
		return requireAuthorizedTask(taskId, user, false);
	}

	private DaywiseTask requireAuthorizedTask(int taskId, MobileUserClaims user, boolean lock) {
		return checkTaskAccess(
				currentSession().get(DaywiseTask.class, taskId, lock ? LockMode.PESSIMISTIC_WRITE : LockMode.NONE),
				user, false, lock);
	}

	private DaywiseTask requireTaskForUpdate(int taskId, MobileUserClaims user, Long expectedRevision) {
		DaywiseTask task = requireAuthorizedTask(taskId, user, true);
		assertTaskRevision(task, expectedRevision);
		return task;
	}

	private DaywiseTask checkTaskAccess(DaywiseTask task, MobileUserClaims user, boolean allowEscalation, boolean lock) {
		if (task == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "task_not_found", "Task not found");
		}
		if (!taskBelongsToCompany(task, user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Task is outside the authenticated company scope");
		}
		Scope scope = completions.scope(task.getSR_NO(), lock);
		boolean allowed = scope != null
				? canReadEnrolledTask(task, scope, completions.actor(user), user)
				: (canAccessTask(task, user) || (allowEscalation && canReadEscalatedTask(task, user)));
		if (!allowed) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have access to this task");
		}
		return task;
	}

	private void requireLegacyTask(int taskId, String message) {
		if (completions.scope(taskId, true) != null) {
			throw MobileTaskCompletionService.conflict(message);
		}
	}

	private boolean canAccessTask(DaywiseTask task, MobileUserClaims user) {
		if (canManageTask(task, user) || isTaskAssignee(task, user)) return true;
		return matchesEmployeeName(task.getTESTER_NAME(), requireActorAccount(user));
	}

	private boolean isTaskAssignee(DaywiseTask task, MobileUserClaims user) {
		loginmaster actor = requireActorAccount(user);
		MobileTaskApiState state = currentSession().get(MobileTaskApiState.class, task.getSR_NO());
		return state == null ? matchesEmployeeName(task.getDEVELOPER_NAME(), actor)
				: Integer.valueOf(actor.getLOGINID()).equals(state.getAssigneeLoginId());
	}

	private boolean canReadEscalatedTask(DaywiseTask task, MobileUserClaims user) {
		MobileTaskApiState state = currentSession().get(MobileTaskApiState.class, task.getSR_NO());
		if (state == null || state.getAssigneeLoginId() == null) return false;
		loginmaster actor = requireActorAccount(user);
		LocalDateTime due = MobileOverdueNotificationService.parseDeadline(task.getEND_DATE());
		if (due == null) return false;
		List<TaskOverdueDelivery> deliveries = currentSession().createQuery(
				"FROM TaskOverdueDelivery WHERE company = :company AND taskSrNo = :taskId"
						+ " AND recipientLoginId = :actorId AND dueAt = :due"
						+ " AND stage = 'REPORTING_MANAGER' AND channel = 'IN_APP' AND deliveryStatus = 'DELIVERED'",
				TaskOverdueDelivery.class)
				.setParameter("company", actor.getCOMPANY()).setParameter("taskId", task.getSR_NO())
				.setParameter("actorId", actor.getLOGINID()).setParameter("due", due).setMaxResults(1).list();
		if (deliveries.isEmpty()) return false;
		loginmaster assignee = currentSession().get(loginmaster.class, state.getAssigneeLoginId());
		if (assignee == null || !actor.getCOMPANY().equalsIgnoreCase(assignee.getCOMPANY())) return false;
		List<loginmaster> directory = currentSession().createQuery(
				"FROM loginmaster WHERE COMPANY = :company", loginmaster.class)
				.setParameter("company", actor.getCOMPANY()).list();
		loginmaster manager = MobileReportingLine.resolveManager(assignee, directory);
		return manager != null && manager.getLOGINID() == actor.getLOGINID();
	}

	private boolean matchesEmployeeName(String name, loginmaster actor) {
		return !isBlank(name) && name.trim().equalsIgnoreCase(trimOrEmpty(actor.getFULL_NAME()))
				&& Integer.valueOf(actor.getLOGINID()).equals(uniqueLoginIdForFullName(name, actor.getCOMPANY()));
	}

	private static boolean isPrivilegedRole(String role) {
		return hasCompanyWideProjectAccess(role) || "Head_Projects".equalsIgnoreCase(role);
	}

	private static boolean hasCompanyWideProjectAccess(String role) {
		return "Admin".equalsIgnoreCase(role)
				|| "MD".equalsIgnoreCase(role);
	}

	private static String requireFullname(MobileUserClaims user) {
		String fullname = user.getFullname() == null ? "" : user.getFullname().trim();
		if (fullname.isEmpty()) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "User fullname missing from token");
		}
		return fullname;
	}

	private static Update_Todays_Progress buildProgressEntry(
			DaywiseTask task, String fullname, String date, String progressText, String status) {
		Update_Todays_Progress log = new Update_Todays_Progress();
		log.setTASK_ID(resolvedTaskKey(task));
		log.setFUNCTION_NAME(task.getFUNCTION_NAME());
		log.setMODULE_NAME(task.getMODULE_NAME());
		log.setCUSTOMER_NAME(task.getCUSTOMERNAME());
		log.setPRODUCT_NAME(task.getPRODUCTSUIT());
		log.setPRODUCT_SUITE(task.getPRODUCTTOOL());
		log.setTASK_DESC(task.getDESCRIPTION());
		log.setDATE(date);
		log.setTODAYS_PROGRESS(progressText);
		log.setFULL_NAME(fullname);
		log.setTASK_TYPE("General");
		log.setSTATUS(status);
		return log;
	}

	private static String resolvedTaskKey(DaywiseTask task) {
		if (task.getTask_ID() != null && !task.getTask_ID().trim().isEmpty()) {
			return task.getTask_ID().trim();
		}
		return nonEmptyOrDefault(task.getCUSTOMERNAME(), "TASK") + "-" + task.getSR_NO();
	}

	private Map<Integer, Scope> completionScopes(List<DaywiseTask> tasks) {
		List<Integer> ids = new ArrayList<>(tasks.size());
		for (DaywiseTask task : tasks) {
			ids.add(task.getSR_NO());
		}
		return completions.scopes(ids);
	}

	private List<DaywiseTask> visibleTasks(List<DaywiseTask> tasks, MobileUserClaims user) {
		Map<Integer, Scope> scopes = completionScopes(tasks);
		if (scopes.isEmpty()) {
			return tasks;
		}
		Actor actor = completions.actor(user);
		List<DaywiseTask> visible = new ArrayList<>(tasks.size());
		for (DaywiseTask task : tasks) {
			Scope scope = scopes.get(task.getSR_NO());
			if (canReadEnrolledTask(task, scope, actor, user)) {
				visible.add(task);
			}
		}
		return visible;
	}

	private List<Map<String, Object>> toTaskMaps(List<DaywiseTask> tasks, MobileUserClaims user) {
		Map<Integer, Scope> scopes = completionScopes(tasks);
		Actor actor = scopes.isEmpty() ? null : completions.actor(user);
		List<Map<String, Object>> list = new ArrayList<>(tasks.size());
		for (DaywiseTask task : tasks) {
			Scope scope = scopes.get(task.getSR_NO());
			if (canReadEnrolledTask(task, scope, actor, user)) {
				list.add(taskWithCompletion(task, scope, actor, user));
			}
		}
		return list;
	}

	private boolean canReadEnrolledTask(
			DaywiseTask task, Scope scope, Actor actor, MobileUserClaims user) {
		if (scope == null) {
			return true;
		}
		if (actor == null || !scope.company.equalsIgnoreCase(actor.company)) {
			return false;
		}
		if (scope.canRead(actor)) {
			return true;
		}
		if (hasCompanyWideProjectAccess(user.getRole())) {
			return true;
		}
		return task.getPROJECT_ID() != null && canManageTask(task, user);
	}

	private Map<String, Object> taskWithCompletion(DaywiseTask task, Scope scope, Actor actor) {
		return taskWithCompletion(task, scope, actor, null);
	}

	private Map<String, Object> taskWithCompletion(
			DaywiseTask task, Scope scope, Actor actor, MobileUserClaims user) {
		Map<String, Object> map = toTaskMap(task);
		if (scope != null) {
			map.put("reassignable", false);
			Map<String, Object> completion = completions.view(scope, task, actor);
			if (completion != null) {
				map.put("completion", completion);
			}
		} else {
			boolean reassignable = user != null && !isClosed(task) && canManageTask(task, user);
			map.put("reassignable", reassignable);
		}
		return map;
	}

	private Map<String, Object> buildProjectStaffing(
			ProjectData project,
			MobileProjectApiState state,
			MobileUserClaims user,
			loginmaster actor,
			DirectoryGraph graph) {
		Map<String, Object> staffing = new LinkedHashMap<>();
		if (state == null) {
			staffing.put("projectManager", null);
			staffing.put("teamLead", null);
			staffing.put("revision", 1L);
			staffing.put("canSetTeamLead", false);
			staffing.put("canAssignTasks", false);
			return staffing;
		}
		loginmaster pm = graph.activeById.get(state.getProjectManagerLoginId());
		loginmaster lead = state.getTeamLeadLoginId() == null
				? null
				: graph.activeById.get(state.getTeamLeadLoginId());
		staffing.put("projectManager", toStaffingPerson(pm));
		staffing.put("teamLead", toStaffingPerson(lead));
		staffing.put("revision", Math.max(1L, state.getRevision()));
		staffing.put("canSetTeamLead", canSetProjectTeamLead(project, state, user, actor));
		staffing.put("canAssignTasks", canAssignProjectTasks(project, state, user, actor));
		return staffing;
	}

	private static Map<String, Object> toStaffingPerson(loginmaster emp) {
		if (emp == null) {
			return null;
		}
		Map<String, Object> person = new LinkedHashMap<>();
		person.put("id", emp.getLOGINID());
		person.put("name", nonEmptyOrDefault(emp.getFULL_NAME(), trimOrEmpty(emp.getUSERNAME())));
		person.put("department", nonEmptyOrDefault(emp.getDEPARTMENT(), "NA"));
		return person;
	}

	private boolean canSetProjectTeamLead(
			ProjectData project, MobileProjectApiState state, MobileUserClaims user, loginmaster actor) {
		if (state == null || actor == null || !projectBelongsToCompany(project, actor.getCOMPANY())) {
			return false;
		}
		if ("MD".equalsIgnoreCase(user.getRole()) || "Admin".equalsIgnoreCase(user.getRole())) {
			return true;
		}
		return state.getProjectManagerLoginId() == actor.getLOGINID();
	}

	private boolean canAssignProjectTasks(
			ProjectData project, MobileProjectApiState state, MobileUserClaims user, loginmaster actor) {
		if (state == null || actor == null || !projectBelongsToCompany(project, actor.getCOMPANY())) {
			return false;
		}
		if ("MD".equalsIgnoreCase(user.getRole()) || "Admin".equalsIgnoreCase(user.getRole())) {
			return true;
		}
		return state.getProjectManagerLoginId() == actor.getLOGINID()
				|| (state.getTeamLeadLoginId() != null && state.getTeamLeadLoginId() == actor.getLOGINID());
	}

	private TreeSet<Integer> resolveEligibleProjectAssigneesWithFallback(
			loginmaster actor,
			ProjectData project,
			MobileProjectApiState projectState,
			DirectoryGraph graph) {
		if (projectState == null) {
			if (!hasFullProjectAccess(project, new MobileUserClaims(
					actor.getUSERNAME(), actor.getFULL_NAME(), actor.getROLE_TYPE(), actor.getCOMPANY(),
					"", actor.getDESIGNATION(), actor.getBRANCH(), actor.getDEPARTMENT(), List.of()))) {
				return new TreeSet<>();
			}
			return new TreeSet<>(hierarchyResolver.resolveDirectoryScope(
					actor, graph, loadCompanyProjects(actor.getCOMPANY()), Map.of()).memberIds);
		}
		TreeSet<Integer> strict = hierarchyResolver.resolveEligibleProjectAssignees(actor, projectState, graph);
		if (!strict.isEmpty()) {
			return strict;
		}
		// Fallback when Team Lead has no direct reports in LOGINMASTER yet (e.g. partial/flat fixtures):
		// allow PM's managed subtree or unattached company employees, still excluding other teams.
		Integer leadId = projectState.getTeamLeadLoginId();
		int pmId = projectState.getProjectManagerLoginId();
		TreeSet<Integer> fallback = new TreeSet<>();
		if (graph.activeById.containsKey(pmId)) {
			for (Integer memberId : graph.collectSubtree(pmId)) {
				if (!memberId.equals(pmId) && !memberId.equals(leadId)) {
					fallback.add(memberId);
				}
			}
			if (!fallback.isEmpty()) {
				return fallback;
			}
		}
		for (Integer id : graph.activeById.keySet()) {
			if (id.equals(pmId) || id.equals(leadId)) continue;
			Integer mgr = graph.managerById.get(id);
			if (mgr == null || mgr.equals(pmId) || mgr.equals(leadId)) {
				fallback.add(id);
			}
		}
		return fallback;
	}

	private List<MobileProjectApiState> loadCompanyProjects(String company) {
		return currentSession().createQuery(
				"FROM MobileProjectApiState WHERE LOWER(company) = LOWER(:company) ORDER BY projectSrNo ASC",
				MobileProjectApiState.class)
				.setParameter("company", trimOrEmpty(company))
				.list();
	}

	private static String resolveTeamLeadLabel(
			loginmaster emp, MobileProjectApiState projectState, DirectoryGraph graph) {
		if (projectState != null && projectState.getTeamLeadLoginId() != null) {
			loginmaster lead = graph.activeById.get(projectState.getTeamLeadLoginId());
			if (lead != null && lead.getLOGINID() != emp.getLOGINID()) {
				return nonEmptyOrDefault(lead.getFULL_NAME(), trimOrEmpty(lead.getUSERNAME()));
			}
		}
		Integer mgrId = graph.managerById.get(emp.getLOGINID());
		loginmaster mgr = mgrId == null ? null : graph.activeById.get(mgrId);
		if (mgr != null && "Team Lead".equalsIgnoreCase(trimOrEmpty(mgr.getROLE_TYPE()))) {
			return nonEmptyOrDefault(mgr.getFULL_NAME(), trimOrEmpty(mgr.getUSERNAME()));
		}
		return "";
	}

	private static String resolveManagerLabel(
			loginmaster emp, MobileProjectApiState projectState, DirectoryGraph graph) {
		if (projectState != null) {
			loginmaster pm = graph.activeById.get(projectState.getProjectManagerLoginId());
			if (pm != null && pm.getLOGINID() != emp.getLOGINID()) {
				return nonEmptyOrDefault(pm.getFULL_NAME(), trimOrEmpty(pm.getUSERNAME()));
			}
		}
		Integer mgrId = graph.managerById.get(emp.getLOGINID());
		loginmaster mgr = mgrId == null ? null : graph.activeById.get(mgrId);
		return mgr == null ? "" : nonEmptyOrDefault(mgr.getFULL_NAME(), trimOrEmpty(mgr.getUSERNAME()));
	}

	private static String projectPayloadHash(MobileCreateProjectRequest req) {
		String[] values = {
				req.getProjectName(), req.getCustomerName(), req.getFunctionName(),
				req.getResponsibility(), req.getProductSuit(), req.getProductTool(),
				req.getProjectManagerId(), req.getTeamLeadId()
		};
		StringBuilder payload = new StringBuilder();
		for (String value : values) {
			payload.append(value == null ? "" : value.trim()).append('\u001f');
		}
		return sha256(payload.toString());
	}

	private Integer resolvedAssigneeId(DaywiseTask task, String company) {
		MobileTaskApiState state = currentSession().get(MobileTaskApiState.class, task.getSR_NO());
		if (state != null && state.getAssigneeLoginId() != null) {
			return state.getAssigneeLoginId();
		}
		return uniqueLoginIdForFullName(task.getDEVELOPER_NAME(), company);
	}

	private Set<Integer> collectProjectAssigneeIds(List<DaywiseTask> tasks, String company) {
		Set<Integer> ids = new TreeSet<>();
		for (DaywiseTask task : tasks) {
			Integer assigneeId = resolvedAssigneeId(task, company);
			if (assigneeId != null && assigneeId > 0) {
				ids.add(assigneeId);
			}
		}
		return ids;
	}

	private Map<Integer, MobileTaskApiState> loadTaskApiStateMap(List<DaywiseTask> tasks) {
		if (tasks.isEmpty()) {
			return Collections.emptyMap();
		}
		List<Integer> ids = new ArrayList<>(tasks.size());
		for (DaywiseTask task : tasks) {
			ids.add(task.getSR_NO());
		}
		List<MobileTaskApiState> states = currentSession().createQuery(
				"FROM MobileTaskApiState WHERE taskSrNo IN (:ids)", MobileTaskApiState.class)
				.setParameterList("ids", ids)
				.list();
		Map<Integer, MobileTaskApiState> map = new HashMap<>(states.size());
		for (MobileTaskApiState state : states) {
			map.put(state.getTaskSrNo(), state);
		}
		return map;
	}

	private static boolean matchesTaskQuery(DaywiseTask task, String lowerQuery) {
		return trimOrEmpty(task.getMODULE_NAME()).toLowerCase(Locale.ROOT).contains(lowerQuery)
				|| resolvedTaskKey(task).toLowerCase(Locale.ROOT).contains(lowerQuery)
				|| trimOrEmpty(task.getDESCRIPTION()).toLowerCase(Locale.ROOT).contains(lowerQuery)
				|| trimOrEmpty(task.getSTATUS()).toLowerCase(Locale.ROOT).contains(lowerQuery)
				|| trimOrEmpty(task.getDEVELOPER_NAME()).toLowerCase(Locale.ROOT).contains(lowerQuery)
				|| trimOrEmpty(task.getSUB_MODULE_NAME()).toLowerCase(Locale.ROOT).contains(lowerQuery);
	}

	private Map<String, Object> buildMemberTaskSummary(
			int projectId,
			int memberId,
			List<DaywiseTask> memberTasks,
			Map<Integer, MobileTaskApiState> apiStateByTaskId,
			Instant now) {
		int openCount = 0;
		int completedCount = 0;
		int overdueCount = 0;
		List<DaywiseTask> openTasks = new ArrayList<>();
		List<DaywiseTask> completedTasks = new ArrayList<>();

		for (DaywiseTask task : memberTasks) {
			String lifecycle = normalizedLifecycleStatus(task.getSTATUS());
			if ("CANCELLED".equals(lifecycle)) {
				continue;
			}
			if ("COMPLETED".equals(lifecycle)) {
				completedCount++;
				completedTasks.add(task);
			} else {
				openCount++;
				Instant due = parseDueInstant(task.getEND_DATE());
				if (due != null && due.isBefore(now)) {
					overdueCount++;
				}
				openTasks.add(task);
			}
		}

		Comparator<DaywiseTask> byRecency = (a, b) -> {
			LocalDateTime timeA = assignmentSortTime(a, apiStateByTaskId.get(a.getSR_NO()));
			LocalDateTime timeB = assignmentSortTime(b, apiStateByTaskId.get(b.getSR_NO()));
			int cmp = timeB.compareTo(timeA);
			if (cmp != 0) {
				return cmp;
			}
			return Integer.compare(b.getSR_NO(), a.getSR_NO());
		};
		openTasks.sort(byRecency);
		completedTasks.sort(byRecency);

		List<Map<String, Object>> previews = new ArrayList<>(2);
		for (DaywiseTask task : openTasks) {
			if (previews.size() >= 2) break;
			previews.add(toTaskPreview(projectId, memberId, task));
		}
		for (DaywiseTask task : completedTasks) {
			if (previews.size() >= 2) break;
			previews.add(toTaskPreview(projectId, memberId, task));
		}

		Map<String, Object> summary = new LinkedHashMap<>();
		summary.put("open", openCount);
		summary.put("completed", completedCount);
		summary.put("overdue", overdueCount);
		summary.put("previews", previews);
		return summary;
	}

	private static Map<String, Object> toTaskPreview(int projectId, int memberId, DaywiseTask task) {
		Map<String, Object> preview = new LinkedHashMap<>();
		preview.put("id", task.getSR_NO());
		preview.put("projectId", projectId);
		preview.put("assigneeId", memberId);
		preview.put("title", nonEmptyOrDefault(task.getMODULE_NAME(), resolvedTaskKey(task)));
		preview.put("status", nonEmptyOrDefault(task.getSTATUS(), "Pending"));
		return preview;
	}

	private static LocalDateTime assignmentSortTime(DaywiseTask task, MobileTaskApiState apiState) {
		if (apiState != null && apiState.getCreatedAt() != null) {
			return apiState.getCreatedAt();
		}
		String rawDate = trimOrEmpty(task.getAssign_date());
		if (!rawDate.isEmpty()) {
			try {
				LocalDate date = LocalDate.parse(rawDate, PROGRESS_DATE_FORMAT);
				String rawTime = trimOrEmpty(task.getAssign_time());
				if (!rawTime.isEmpty()) {
					try {
						return date.atTime(java.time.LocalTime.parse(rawTime, ASSIGN_TIME_FORMAT));
					} catch (DateTimeParseException ignored) {
						// fall back to start of day
					}
				}
				return date.atStartOfDay();
			} catch (DateTimeParseException ignored) {
				// fall back to epoch
			}
		}
		return LocalDateTime.MIN;
	}

	private Map<String, Object> toTaskMap(DaywiseTask task) {
		Map<String, Object> map = new LinkedHashMap<>();
		ProjectData project = resolveProject(task);
		MobileTaskApiState apiState = currentSession().get(MobileTaskApiState.class, task.getSR_NO());
		map.put("id", task.getSR_NO());
		map.put("taskId", resolvedTaskKey(task));
		map.put("reference", resolvedTaskKey(task));
		map.put("projectId", project == null ? null : project.getSR_NO());
		map.put("projectName", project == null ? null : nonEmptyOrDefault(project.getPROJECTNAME(), "NA"));
		Map<String, Object> projectInfo = null;
		if (project != null) {
			projectInfo = new LinkedHashMap<>();
			projectInfo.put("id", project.getSR_NO());
			projectInfo.put("name", nonEmptyOrDefault(project.getPROJECTNAME(), "NA"));
		}
		map.put("project", projectInfo);
		map.put("customer", nonEmptyOrDefault(task.getCUSTOMERNAME(), "NA"));
		map.put("productSuit", nonEmptyOrDefault(task.getPRODUCTSUIT(), "NA"));
		map.put("productTool", nonEmptyOrDefault(task.getPRODUCTTOOL(), "NA"));
		map.put("functionName", nonEmptyOrDefault(task.getFUNCTION_NAME(), "NA"));
		map.put("module", nonEmptyOrDefault(task.getMODULE_NAME(), "NA"));
		map.put("title", nonEmptyOrDefault(task.getMODULE_NAME(), "NA"));
		map.put("subModule", nonEmptyOrDefault(task.getSUB_MODULE_NAME(), "NA"));
		map.put("description", nonEmptyOrDefault(task.getDESCRIPTION(), "NA"));
		map.put("responsibility", nonEmptyOrDefault(task.getRESPONSIBILITY(), "NA"));
		map.put("status", nonEmptyOrDefault(task.getSTATUS(), "NA"));
		map.put("lifecycleStatus", normalizedLifecycleStatus(task.getSTATUS()));
		map.put("priority", nonEmptyOrDefault(task.getPRIORITY(), "NA"));
		map.put("weightage", nonEmptyOrDefault(task.getWEIGHTAGE(), "0"));
		map.put("assignedBy", nonEmptyOrDefault(task.getASSIGNBY(), "NA"));
		map.put("assignedTo", nonEmptyOrDefault(task.getDEVELOPER_NAME(), "NA"));
		map.put("assigneeId", apiState != null && apiState.getAssigneeLoginId() != null
				? apiState.getAssigneeLoginId() : uniqueLoginIdForFullName(task.getDEVELOPER_NAME()));
		Integer assignedById = apiState == null ? uniqueLoginIdForFullName(task.getASSIGNBY())
				: (apiState.getActorLoginId() > 0 ? Integer.valueOf(apiState.getActorLoginId()) : null);
		map.put("assignedById", assignedById);
		map.put("teamLeader", nonEmptyOrDefault(task.getTEAM_LEADER(), "NA"));
		map.put("manager", nonEmptyOrDefault(task.getMANAGER_NAME(), "NA"));
		map.put("tester", nonEmptyOrDefault(task.getTESTER_NAME(), "NA"));
		map.put("assignedDate", nonEmptyOrDefault(task.getAssign_date(), "NA"));
		map.put("startDate", nonEmptyOrDefault(task.getSTART_DATE(), "NA"));
		map.put("endDate", nonEmptyOrDefault(task.getEND_DATE(), "NA"));
		map.put("dueAt", normalizedDueAt(task.getEND_DATE()));
		map.put("taskUpdateDate", nonEmptyOrDefault(task.getTaskUpdateDate(), "NA"));
		map.put("updateDateStatus", nonEmptyOrDefault(task.getUpdateDate_Status(), ""));
		map.put("dateRequestStatus", isBlank(task.getUpdateDate_Status()) ? null : task.getUpdateDate_Status());
		map.put("revision", currentTaskRevision(task));
		map.put("proposedStartDate", nonEmptyOrDefault(task.getUpdateStarts_Date(), ""));
		map.put("proposedEndDate", nonEmptyOrDefault(task.getUpdateEnd_Date(), ""));
		map.put("remark", nonEmptyOrDefault(task.getREMARK(), "NA"));
		return map;
	}

	private static Map<String, Object> toWorkLogMap(Update_Todays_Progress log) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", log.getSR_NO());
		map.put("taskId", nonEmptyOrDefault(log.getTASK_ID(), "NA"));
		map.put("date", nonEmptyOrDefault(log.getDATE(), "NA"));
		map.put("note", nonEmptyOrDefault(log.getTODAYS_PROGRESS(), ""));
		map.put("status", nonEmptyOrDefault(log.getSTATUS(), "NA"));
		map.put("taskType", nonEmptyOrDefault(log.getTASK_TYPE(), "General"));
		map.put("author", nonEmptyOrDefault(log.getFULL_NAME(), "NA"));
		return map;
	}

	private static String nonEmptyOrDefault(String value, String fallback) {
		return (value == null || value.trim().isEmpty() || "undefined".equalsIgnoreCase(value.trim()))
				? fallback
				: value.trim();
	}

	private static boolean isBlank(String value) {
		return value == null || value.trim().isEmpty();
	}

	private static String trimOrEmpty(String value) {
		return value == null ? "" : value.trim();
	}

	private static final class ProjectSummary {
		private final String customer;
		private final String productSuit;
		private final String productTool;
		private String functionName;
		private Integer projectId;
		private String projectCode;
		private String projectName;
		private String responsibility;
		private String submittedBy;
		private Integer projectManagerId;
		private Integer teamLeadId;
		private String company;
		private int totalTasks;
		private int pendingTasks;
		private int completedTasks;
		private int openTasks;
		private int overdueTasks;
		private int blockedTasks;
		private int cancelledTasks;

		ProjectSummary(String customer, String productSuit, String productTool, String functionName) {
			this.customer = customer;
			this.productSuit = productSuit;
			this.productTool = productTool;
			this.functionName = nonEmptyOrDefault(functionName, "NA");
			this.projectName = customer + " - " + productTool;
		}

		void recordTask(DaywiseTask task) {
			String status = trimOrEmpty(task.getSTATUS());
			if ("cancelled".equalsIgnoreCase(status) || "canceled".equalsIgnoreCase(status)) {
				cancelledTasks++;
				return;
			}
			totalTasks++;
			if ("completed".equalsIgnoreCase(status)) {
				completedTasks++;
			} else {
				openTasks++;
				if ("pending".equalsIgnoreCase(status)) pendingTasks++;
				if (status.toLowerCase(Locale.ROOT).contains("blocked")) blockedTasks++;
				Instant due = parseDueInstant(task.getEND_DATE());
				if (due != null && due.isBefore(Instant.now())) overdueTasks++;
			}
		}

		void attachProjectData(ProjectData pd, MobileProjectApiState state) {
			this.projectId = pd.getSR_NO();
			this.projectCode = pd.getTask_ID();
			if (!isBlank(pd.getPROJECTNAME())) {
				this.projectName = pd.getPROJECTNAME().trim();
			}
			if (!isBlank(pd.getFUNCTION_NAME())) {
				this.functionName = pd.getFUNCTION_NAME().trim();
			}
			this.responsibility = nonEmptyOrDefault(pd.getRESPONSIBILITY(), "NA");
			this.submittedBy = nonEmptyOrDefault(pd.getSUBMITTEDBY(), "NA");
			this.projectManagerId = state == null ? null : state.getProjectManagerLoginId();
			this.teamLeadId = state == null ? null : state.getTeamLeadLoginId();
			this.company = state == null ? null : state.getCompany();
		}

		boolean matches(String lowerFilter) {
			return customer.toLowerCase(Locale.ROOT).contains(lowerFilter)
					|| productSuit.toLowerCase(Locale.ROOT).contains(lowerFilter)
					|| productTool.toLowerCase(Locale.ROOT).contains(lowerFilter)
					|| projectName.toLowerCase(Locale.ROOT).contains(lowerFilter);
		}

		Map<String, Object> toMap() {
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("id", projectId);
			map.put("projectCode", projectCode);
			map.put("projectName", projectName);
			map.put("customer", customer);
			map.put("productSuit", productSuit);
			map.put("productTool", productTool);
			map.put("functionName", functionName);
			map.put("responsibility", responsibility == null ? "NA" : responsibility);
			map.put("submittedBy", submittedBy == null ? "NA" : submittedBy);
			map.put("projectManagerId", projectManagerId);
			map.put("teamLeadId", teamLeadId);
			map.put("company", company);
			map.put("totalTasks", totalTasks);
			map.put("openTasks", openTasks);
			map.put("pendingTasks", pendingTasks);
			map.put("completedTasks", completedTasks);
			map.put("overdueTasks", overdueTasks);
			map.put("blockedTasks", blockedTasks);
			map.put("cancelledTasks", cancelledTasks);
			map.put("completionPercentage", totalTasks == 0 ? null
					: Math.round((completedTasks * 10000.0d) / totalTasks) / 100.0d);
			return map;
		}
	}
}
