package com.velox.itsm.api;

import static com.velox.itsm.api.MobileAdminSupport.deletedId;
import static com.velox.itsm.api.MobileAdminSupport.nextId;
import static com.velox.itsm.api.MobileAdminSupport.optField;
import static com.velox.itsm.api.MobileAdminSupport.reqField;
import static com.velox.itsm.api.MobileAdminSupport.requireEntity;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.hibernate.LockMode;
import org.hibernate.Query;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.velox.itsm.api.MobileTaskCompletionService.Actor;
import com.velox.itsm.api.MobileTaskCompletionService.Scope;
import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.MainTaskDetails;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.ProjectNameMaster;
import com.velox.itsm.model.ReviseDateHistory;
import com.velox.itsm.model.TEAM_MASTER;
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

	public MobilePmsService(SessionFactory sessionFactory, MobileTaskCompletionService completions) {
		this.sessionFactory = sessionFactory;
		this.completions = completions;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> getAssignedToMe(MobileUserClaims user) {
		String fullname = requireFullname(user);
		Query query = currentSession().createQuery(
				"FROM DaywiseTask WHERE STATUS = 'Pending' "
						+ "AND (updateDate_Status IS NULL OR updateDate_Status = '' OR updateDate_Status = 'Date Approved') "
						+ "AND DEVELOPER_NAME = :fullname ORDER BY SR_NO DESC");
		query.setParameter("fullname", fullname);
		return toTaskMaps(query.list(), user);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> getAssignedByMe(MobileUserClaims user) {
		String fullname = requireFullname(user);
		Query query = currentSession().createQuery(
				"FROM DaywiseTask WHERE ASSIGNBY = :fullname ORDER BY SR_NO DESC");
		query.setParameter("fullname", fullname);
		return toTaskMaps(query.list(), user);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> getCompletedTasks(MobileUserClaims user) {
		String fullname = requireFullname(user);
		Query query = currentSession().createQuery(
				"FROM DaywiseTask WHERE STATUS = 'Completed' AND DEVELOPER_NAME = :fullname ORDER BY SR_NO DESC");
		query.setParameter("fullname", fullname);
		return toTaskMaps(query.list(), user);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getTaskDetail(int taskId, MobileUserClaims user) {
		DaywiseTask task = requireAuthorizedTask(taskId, user);
		Scope scope = completions.scope(taskId, false);
		Map<String, Object> detail = taskWithCompletion(task, scope, scope == null ? null : completions.actor(user));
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
		String trimmedNote = note == null ? "" : note.trim();
		if (trimmedNote.isEmpty() || trimmedNote.length() > 255) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"note is required and must be at most 255 characters");
		}
		DaywiseTask task = requireAuthorizedTask(taskId, user, true);
		Scope scope = completions.scope(taskId, true);
		if (scope != null && (!scope.canWriteProgress(completions.actor(user)) || MobileTaskCompletionService.isClosed(task))) {
			throw MobileTaskCompletionService.forbidden();
		}
		if (scope != null && !hasUniqueWorkLogKey(task, resolvedTaskKey(task))) {
			throw MobileTaskCompletionService.conflict("This task's work log key must be reconciled before recording progress");
		}
		String today = LocalDateTime.now().format(PROGRESS_DATE_FORMAT);

		Update_Todays_Progress log = buildProgressEntry(
				task, requireFullname(user), today, trimmedNote, nonEmptyOrDefault(task.getSTATUS(), "In Progress"));
		currentSession().save(log);
		return toWorkLogMap(log);
	}

	public Map<String, Object> completeTask(int taskId, MobileUserClaims user) {
		DaywiseTask task = requireAuthorizedTask(taskId, user, true);
		requireLegacyTask(taskId, "Submit this task for completion approval");
		String fullname = requireFullname(user);
		if (!isPrivilegedRole(user.getRole()) && !fullname.equals(task.getDEVELOPER_NAME())) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only the assigned developer can complete this task");
		}
		if ("Completed".equalsIgnoreCase(task.getSTATUS())) {
			return toTaskMap(task);
		}

		closeTask(task, fullname);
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
				() -> closeTask(task, actor.name)));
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
				items.add(taskWithCompletion(task, scope, actor));
			}
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("items", items);
		result.put("nextCursor", page.size() > limit ? String.valueOf(page.get(limit - 1).taskId) : null);
		return result;
	}

	private void closeTask(DaywiseTask task, String fullname) {
		LocalDateTime now = LocalDateTime.now();
		task.setSTATUS("Completed");
		task.setTaskUpdateDate(now.format(TASK_UPDATE_FORMAT));
		currentSession().update(task);

		Update_Todays_Progress log = buildProgressEntry(
				task, fullname, now.format(PROGRESS_DATE_FORMAT), "Task Completed", "Completed");
		currentSession().save(log);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> getProjects(MobileUserClaims user, String searchQuery) {
		String fullname = requireFullname(user);
		boolean privileged = isPrivilegedRole(user.getRole());
		String filter = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);

		Map<String, ProjectSummary> grouped = new LinkedHashMap<>();

		StringBuilder taskHql = new StringBuilder("FROM DaywiseTask ");
		if (!privileged) {
			taskHql.append("WHERE DEVELOPER_NAME = :fullname OR ASSIGNBY = :fullname "
					+ "OR TEAM_LEADER = :fullname OR MANAGER_NAME = :fullname OR TESTER_NAME = :fullname ");
		}
		taskHql.append("ORDER BY SR_NO DESC");
		Query taskQuery = currentSession().createQuery(taskHql.toString());
		if (!privileged) {
			taskQuery.setParameter("fullname", fullname);
		}
		List<DaywiseTask> tasks = taskQuery.list();
		for (DaywiseTask task : visibleTasks(tasks, user)) {
			String customer = nonEmptyOrDefault(task.getCUSTOMERNAME(), "General");
			String suite = nonEmptyOrDefault(task.getPRODUCTSUIT(), "NA");
			String tool = nonEmptyOrDefault(task.getPRODUCTTOOL(), "NA");
			String key = projectKey(customer, suite, tool);
			ProjectSummary summary = grouped.computeIfAbsent(key,
					k -> new ProjectSummary(customer, suite, tool, task.getFUNCTION_NAME()));
			summary.recordTask(task.getSTATUS());
		}

		StringBuilder pdHql = new StringBuilder("FROM ProjectData ");
		if (!privileged) {
			pdHql.append("WHERE SUBMITTEDBY = :fullname ");
		}
		pdHql.append("ORDER BY SR_NO DESC");
		Query pdQuery = currentSession().createQuery(pdHql.toString());
		if (!privileged) {
			pdQuery.setParameter("fullname", fullname);
		}
		List<ProjectData> projectRows = pdQuery.list();
		for (ProjectData pd : projectRows) {
			String customer = nonEmptyOrDefault(pd.getCUSTOMERNAME(), "General");
			String suite = nonEmptyOrDefault(pd.getPRODUCTSUIT(), "NA");
			String tool = nonEmptyOrDefault(pd.getPRODUCTTOOL(), "NA");
			String key = projectKey(customer, suite, tool);
			ProjectSummary summary = grouped.computeIfAbsent(key,
					k -> new ProjectSummary(customer, suite, tool, pd.getFUNCTION_NAME()));
			summary.attachProjectData(pd);
		}

		List<Map<String, Object>> result = new ArrayList<>();
		for (ProjectSummary summary : grouped.values()) {
			if (!filter.isEmpty() && !summary.matches(filter)) {
				continue;
			}
			result.add(summary.toMap());
		}
		return result;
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
		return toTaskMaps(query.list(), user);
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> createProject(MobileCreateProjectRequest req, MobileUserClaims user) {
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

		ProjectSummary summary = new ProjectSummary(customerName, productSuit, productTool, functionName);
		summary.attachProjectData(pd);
		return summary.toMap();
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getAssignOptions(MobileUserClaims user, String searchQuery) {
		String filter = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
		StringBuilder hql = new StringBuilder(
				"FROM loginmaster WHERE COMPANY = :company AND FULL_NAME IS NOT NULL AND FULL_NAME <> '' ");
		hql.append("ORDER BY FULL_NAME ASC");
		Query userQuery = currentSession().createQuery(hql.toString());
		userQuery.setParameter("company", trimOrEmpty(user.getCompany()));
		List<loginmaster> users = userQuery.list();

		List<Map<String, Object>> assignees = new ArrayList<>();
		for (loginmaster lm : users) {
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

	public Map<String, Object> createTask(MobileCreateTaskRequest req, MobileUserClaims user) {
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Task payload is required");
		}
		String customer = trimOrEmpty(req.getCustomer());
		String productSuit = trimOrEmpty(req.getProductSuit());
		String productTool = trimOrEmpty(req.getProductTool());
		String module = trimOrEmpty(req.getModule());
		String description = trimOrEmpty(req.getDescription());
		String assignedTo = trimOrEmpty(req.getAssignedTo());

		if (customer.isEmpty() || productSuit.isEmpty() || productTool.isEmpty()
				|| module.isEmpty() || assignedTo.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"customer, productSuit, productTool, module, and assignedTo are required");
		}

		Integer maxSrNo = (Integer) currentSession()
				.createQuery("SELECT MAX(SR_NO) FROM DaywiseTask")
				.uniqueResult();
		int nextSrNo = maxSrNo == null ? 1 : maxSrNo + 1;

		LocalDateTime now = LocalDateTime.now();
		DaywiseTask task = new DaywiseTask();
		task.setSR_NO(nextSrNo);
		task.setTask_ID(customer + "-" + nextSrNo);
		task.setCUSTOMERNAME(customer);
		task.setPRODUCTSUIT(productSuit);
		task.setPRODUCTTOOL(productTool);
		task.setFUNCTION_NAME(nonEmptyOrDefault(req.getFunctionName(), "DEVELOPMENT"));
		task.setMODULE_NAME(module);
		task.setSUB_MODULE_NAME(nonEmptyOrDefault(req.getSubModule(), "NA"));
		task.setDESCRIPTION(description.isEmpty() ? module : description);
		task.setRESPONSIBILITY(nonEmptyOrDefault(req.getResponsibility(), "Developer"));
		task.setPRIORITY(nonEmptyOrDefault(req.getPriority(), "Medium"));
		task.setWEIGHTAGE(nonEmptyOrDefault(req.getWeightage(), "0"));
		task.setASSIGNBY(requireFullname(user));
		task.setDEVELOPER_NAME(assignedTo);
		task.setTEAM_LEADER(nonEmptyOrDefault(req.getTeamLeader(), requireFullname(user)));
		task.setMANAGER_NAME(nonEmptyOrDefault(req.getManager(), ""));
		task.setTESTER_NAME(nonEmptyOrDefault(req.getTester(), ""));
		task.setSTART_DATE(trimOrEmpty(req.getStartDate()));
		task.setEND_DATE(trimOrEmpty(req.getEndDate()));
		task.setREMARK(nonEmptyOrDefault(req.getRemark(), "NA"));
		task.setSTATUS("Pending");
		task.setAssign_date(now.format(PROGRESS_DATE_FORMAT));
		task.setAssign_time(now.format(ASSIGN_TIME_FORMAT));

		currentSession().save(task);
		return toTaskMap(task);
	}

	public Map<String, Object> reassignTask(int taskId, String assignedTo, MobileUserClaims user) {
		String targetAssignee = trimOrEmpty(assignedTo);
		if (targetAssignee.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "assignedTo is required");
		}
		DaywiseTask task = requireAuthorizedTask(taskId, user, true);
		requireLegacyTask(taskId, "Update the enrollment before reassigning this task");
		if (!canManageTask(task, user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only the assigner, team leader, manager, or admin can reassign this task");
		}
		if ("Completed".equalsIgnoreCase(task.getSTATUS())) {
			throw new MobileApiException(HttpStatus.CONFLICT, "task_completed",
					"Completed tasks cannot be reassigned");
		}
		task.setDEVELOPER_NAME(targetAssignee);
		task.setTaskUpdateDate(LocalDateTime.now().format(TASK_UPDATE_FORMAT));
		currentSession().update(task);
		return toTaskMap(task);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> getDateRequests(MobileUserClaims user, String scope) {
		String fullname = requireFullname(user);
		boolean privileged = isPrivilegedRole(user.getRole());
		String normalizedScope = scope == null ? "all" : scope.trim().toLowerCase(Locale.ROOT);

		StringBuilder hql = new StringBuilder(
				"FROM DaywiseTask WHERE updateDate_Status = 'Pending for approval' ");
		if ("mine".equals(normalizedScope)) {
			hql.append("AND (DEVELOPER_NAME = :fullname OR dateUpdateBy = :fullname) ");
		} else if ("review".equals(normalizedScope)) {
			if (!privileged) {
				hql.append("AND (TEAM_LEADER = :fullname OR MANAGER_NAME = :fullname OR ASSIGNBY = :fullname) ");
			}
		} else if (!privileged) {
			hql.append("AND (DEVELOPER_NAME = :fullname OR dateUpdateBy = :fullname "
					+ "OR TEAM_LEADER = :fullname OR MANAGER_NAME = :fullname OR ASSIGNBY = :fullname) ");
		}
		hql.append("ORDER BY SR_NO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (hql.indexOf(":fullname") >= 0) {
			query.setParameter("fullname", fullname);
		}
		return toTaskMaps(query.list(), user);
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
		DaywiseTask task = requireAuthorizedTask(taskId, user);
		if ("Completed".equalsIgnoreCase(task.getSTATUS())) {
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
		return toTaskMap(task);
	}

	public Map<String, Object> decideDateRevision(int taskId, MobileDateDecisionRequest req, MobileUserClaims user) {
		DaywiseTask task = requireAuthorizedTask(taskId, user);
		if (!canManageTask(task, user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only a team leader, manager, assigner, or admin can review date requests");
		}
		if (!"Pending for approval".equalsIgnoreCase(trimOrEmpty(task.getUpdateDate_Status()))) {
			throw new MobileApiException(HttpStatus.CONFLICT, "no_pending_date_request",
					"Task does not have a pending date revision request");
		}
		String fullname = requireFullname(user);
		if (!isPrivilegedRole(user.getRole()) && fullname.equals(task.getDateUpdateBy())) {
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
		return toTaskMap(task);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getProjectDetail(int projectId, MobileUserClaims user) {
		ProjectData pd = requireEntity(currentSession(), ProjectData.class, projectId, "Project not found");
		String fullname = requireFullname(user);
		Query taskQuery = currentSession().createQuery(
				"FROM DaywiseTask WHERE CUSTOMERNAME = :customer AND PRODUCTSUIT = :suite "
						+ "AND PRODUCTTOOL = :tool ORDER BY SR_NO DESC");
		taskQuery.setParameter("customer", trimOrEmpty(pd.getCUSTOMERNAME()));
		taskQuery.setParameter("suite", trimOrEmpty(pd.getPRODUCTSUIT()));
		taskQuery.setParameter("tool", trimOrEmpty(pd.getPRODUCTTOOL()));
		List<DaywiseTask> tasks = visibleTasks(taskQuery.list(), user);
		if (!isPrivilegedRole(user.getRole()) && !fullname.equals(pd.getSUBMITTEDBY())
				&& tasks.stream().noneMatch(task -> canAccessTask(task, user))) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", "You do not have access to this project");
		}

		ProjectSummary summary = new ProjectSummary(
				nonEmptyOrDefault(pd.getCUSTOMERNAME(), "General"),
				nonEmptyOrDefault(pd.getPRODUCTSUIT(), "NA"),
				nonEmptyOrDefault(pd.getPRODUCTTOOL(), "NA"),
				pd.getFUNCTION_NAME());
		summary.attachProjectData(pd);
		for (DaywiseTask t : tasks) {
			summary.recordTask(t.getSTATUS());
		}
		Map<String, Object> detail = summary.toMap();
		detail.put("tasks", toTaskMaps(tasks, user));
		return detail;
	}

	public Map<String, Object> deleteProject(int projectId, MobileUserClaims user) {
		if (!isPrivilegedRole(user.getRole())) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only Admin, MD, or Head_Projects can delete projects");
		}
		ProjectData pd = requireEntity(currentSession(), ProjectData.class, projectId, "Project not found");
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
		String newStatus = reqField(body, "status");
		DaywiseTask task = requireAuthorizedTask(taskId, user, true);
		requireLegacyTask(taskId, "Use the completion workflow to change this task status");
		String fullname = requireFullname(user);
		if (!isPrivilegedRole(user.getRole())
				&& !canManageTask(task, user)
				&& !fullname.equals(task.getDEVELOPER_NAME())) {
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
		DaywiseTask task = requireAuthorizedTask(taskId, user, true);
		requireLegacyTask(taskId, "A task enrolled in completion approval cannot be deleted");
		if (!canManageTask(task, user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only a manager, team leader, assigner, or admin can delete tasks");
		}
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

	private static boolean canManageTask(DaywiseTask task, MobileUserClaims user) {
		if (isPrivilegedRole(user.getRole())) {
			return true;
		}
		String fullname = requireFullname(user);
		return fullname.equals(task.getASSIGNBY())
				|| fullname.equals(task.getTEAM_LEADER())
				|| fullname.equals(task.getMANAGER_NAME());
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	private DaywiseTask requireAuthorizedTask(int taskId, MobileUserClaims user) {
		return requireAuthorizedTask(taskId, user, false);
	}

	private DaywiseTask requireAuthorizedTask(int taskId, MobileUserClaims user, boolean lock) {
		DaywiseTask task = currentSession().get(DaywiseTask.class, taskId, lock ? LockMode.PESSIMISTIC_WRITE : LockMode.NONE);
		if (task == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "task_not_found", "Task not found");
		}
		Scope scope = completions.scope(taskId, lock);
		if (scope == null ? !canAccessTask(task, user) : !scope.canRead(completions.actor(user))) {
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

	private static boolean canAccessTask(DaywiseTask task, MobileUserClaims user) {
		if (isPrivilegedRole(user.getRole())) {
			return true;
		}
		String fullname = requireFullname(user);
		return fullname.equals(task.getDEVELOPER_NAME())
				|| fullname.equals(task.getASSIGNBY())
				|| fullname.equals(task.getTEAM_LEADER())
				|| fullname.equals(task.getMANAGER_NAME())
				|| fullname.equals(task.getTESTER_NAME());
	}

	private static boolean isPrivilegedRole(String role) {
		if (role == null) {
			return false;
		}
		return "Admin".equalsIgnoreCase(role)
				|| "MD".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role);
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
			if (scope == null || scope.canRead(actor)) {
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
			if (scope == null || scope.canRead(actor)) {
				list.add(taskWithCompletion(task, scope, actor));
			}
		}
		return list;
	}

	private Map<String, Object> taskWithCompletion(DaywiseTask task, Scope scope, Actor actor) {
		Map<String, Object> map = toTaskMap(task);
		if (scope != null) {
			map.put("reassignable", false);
			Map<String, Object> completion = completions.view(scope, task, actor);
			if (completion != null) {
				map.put("completion", completion);
			}
		}
		return map;
	}

	private static Map<String, Object> toTaskMap(DaywiseTask task) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", task.getSR_NO());
		map.put("taskId", resolvedTaskKey(task));
		map.put("customer", nonEmptyOrDefault(task.getCUSTOMERNAME(), "NA"));
		map.put("productSuit", nonEmptyOrDefault(task.getPRODUCTSUIT(), "NA"));
		map.put("productTool", nonEmptyOrDefault(task.getPRODUCTTOOL(), "NA"));
		map.put("functionName", nonEmptyOrDefault(task.getFUNCTION_NAME(), "NA"));
		map.put("module", nonEmptyOrDefault(task.getMODULE_NAME(), "NA"));
		map.put("subModule", nonEmptyOrDefault(task.getSUB_MODULE_NAME(), "NA"));
		map.put("description", nonEmptyOrDefault(task.getDESCRIPTION(), "NA"));
		map.put("responsibility", nonEmptyOrDefault(task.getRESPONSIBILITY(), "NA"));
		map.put("status", nonEmptyOrDefault(task.getSTATUS(), "NA"));
		map.put("priority", nonEmptyOrDefault(task.getPRIORITY(), "NA"));
		map.put("weightage", nonEmptyOrDefault(task.getWEIGHTAGE(), "0"));
		map.put("assignedBy", nonEmptyOrDefault(task.getASSIGNBY(), "NA"));
		map.put("assignedTo", nonEmptyOrDefault(task.getDEVELOPER_NAME(), "NA"));
		map.put("teamLeader", nonEmptyOrDefault(task.getTEAM_LEADER(), "NA"));
		map.put("manager", nonEmptyOrDefault(task.getMANAGER_NAME(), "NA"));
		map.put("tester", nonEmptyOrDefault(task.getTESTER_NAME(), "NA"));
		map.put("assignedDate", nonEmptyOrDefault(task.getAssign_date(), "NA"));
		map.put("startDate", nonEmptyOrDefault(task.getSTART_DATE(), "NA"));
		map.put("endDate", nonEmptyOrDefault(task.getEND_DATE(), "NA"));
		map.put("taskUpdateDate", nonEmptyOrDefault(task.getTaskUpdateDate(), "NA"));
		map.put("updateDateStatus", nonEmptyOrDefault(task.getUpdateDate_Status(), ""));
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

	private static String projectKey(String customer, String suite, String tool) {
		return customer.toLowerCase(Locale.ROOT) + "|"
				+ suite.toLowerCase(Locale.ROOT) + "|"
				+ tool.toLowerCase(Locale.ROOT);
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
		private int totalTasks;
		private int pendingTasks;
		private int completedTasks;

		ProjectSummary(String customer, String productSuit, String productTool, String functionName) {
			this.customer = customer;
			this.productSuit = productSuit;
			this.productTool = productTool;
			this.functionName = nonEmptyOrDefault(functionName, "NA");
			this.projectName = customer + " - " + productTool;
		}

		void recordTask(String status) {
			totalTasks++;
			if ("Completed".equalsIgnoreCase(status)) {
				completedTasks++;
			} else if ("Pending".equalsIgnoreCase(status)) {
				pendingTasks++;
			}
		}

		void attachProjectData(ProjectData pd) {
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
			map.put("totalTasks", totalTasks);
			map.put("pendingTasks", pendingTasks);
			map.put("completedTasks", completedTasks);
			return map;
		}
	}
}
