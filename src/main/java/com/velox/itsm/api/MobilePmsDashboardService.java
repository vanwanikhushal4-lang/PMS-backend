package com.velox.itsm.api;

import static com.velox.itsm.api.MobileAdminSupport.nextId;
import static com.velox.itsm.api.MobileAdminSupport.optField;
import static com.velox.itsm.api.MobileAdminSupport.reqField;
import static com.velox.itsm.api.MobileAdminSupport.requireEntity;
import static com.velox.itsm.api.MobileApiResponses.nonEmptyOr;
import static com.velox.itsm.api.MobileApiResponses.trim;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import org.hibernate.Query;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.velox.itsm.model.AssignTaskDetails;
import com.velox.itsm.model.ClientFeedback;
import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.TeamFeedback;
import com.velox.itsm.model.TlMaster;
import com.velox.itsm.model.loginmaster;

/**
 * PMS analytics, delayed/on-hold task tracking, handover tasks, and team/client feedback services.
 */
@Service
@Transactional
public class MobilePmsDashboardService {

	private static final DateTimeFormatter DMY_DASH = DateTimeFormatter.ofPattern("dd-MM-yyyy");
	private static final DateTimeFormatter DMY_DOT = DateTimeFormatter.ofPattern("dd.MM.yyyy");
	private static final DateTimeFormatter YMD_DASH = DateTimeFormatter.ofPattern("yyyy-MM-dd");
	private static final ZoneId REPORT_ZONE = ZoneId.of("Asia/Kolkata");
	private static final long MAX_REPORT_RANGE_DAYS = 366L;
	private static final Set<String> ACTIVE_TASK_STATUSES = Set.of(
			"pending", "open", "in progress", "work in progress", "wip", "ongoing", "started");
	private static final Set<String> PAUSED_OR_CANCELLED_TASK_STATUSES = Set.of(
			"on hold", "hold", "cancelled", "canceled");
	private static final List<DateTimeFormatter> LOCAL_DEADLINE_TIMES = List.of(
			DateTimeFormatter.ISO_LOCAL_DATE_TIME,
			DateTimeFormatter.ofPattern("d.M.uuuu H:mm[:ss]"),
			DateTimeFormatter.ofPattern("d-M-uuuu H:mm[:ss]"),
			DateTimeFormatter.ofPattern("uuuu-MM-dd H:mm[:ss]"));

	private final SessionFactory sessionFactory;

	public MobilePmsDashboardService(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getDashboard(MobileUserClaims user) {
		List<DaywiseTask> tasks = loadScopedTasks(user);
		List<ProjectData> projects = loadScopedProjects(user);
		LocalDate today = LocalDate.now();

		int completedTasks = 0;
		int pendingTasks = 0;
		int onHoldTasks = 0;
		int delayedTasks = 0;
		int pendingDateRequests = 0;
		Map<String, ProjectStats> byProject = new LinkedHashMap<>();

		for (DaywiseTask t : tasks) {
			String status = trim(t.getSTATUS());
			String customer = nonEmptyOr(t.getCUSTOMERNAME(), "General");
			String suite = nonEmptyOr(t.getPRODUCTSUIT(), "NA");
			String tool = nonEmptyOr(t.getPRODUCTTOOL(), "NA");
			String key = customer + "|" + suite + "|" + tool;
			ProjectStats stats = byProject.computeIfAbsent(key, k -> new ProjectStats(customer, suite, tool));

			stats.total++;
			if ("Completed".equalsIgnoreCase(status)) {
				completedTasks++;
				stats.completed++;
			} else if ("On Hold".equalsIgnoreCase(status) || "Hold".equalsIgnoreCase(status)) {
				onHoldTasks++;
				stats.onHold++;
			} else {
				pendingTasks++;
				stats.pending++;
				if (isPastDue(t.getEND_DATE(), today)) {
					delayedTasks++;
					stats.delayed++;
				}
			}
			if ("Pending for approval".equalsIgnoreCase(trim(t.getUpdateDate_Status()))) {
				pendingDateRequests++;
			}
		}

		for (ProjectData pd : projects) {
			String customer = nonEmptyOr(pd.getCUSTOMERNAME(), "General");
			String suite = nonEmptyOr(pd.getPRODUCTSUIT(), "NA");
			String tool = nonEmptyOr(pd.getPRODUCTTOOL(), "NA");
			byProject.computeIfAbsent(customer + "|" + suite + "|" + tool,
					k -> new ProjectStats(customer, suite, tool));
		}

		int onTrackProjects = 0;
		int completedProjects = 0;
		int delayedProjects = 0;
		int onHoldProjects = 0;
		List<Map<String, Object>> projectSummary = new ArrayList<>();
		for (ProjectStats ps : byProject.values()) {
			String health;
			if (ps.total > 0 && ps.completed == ps.total) {
				health = "Completed";
				completedProjects++;
			} else if (ps.delayed > 0) {
				health = "Delayed";
				delayedProjects++;
			} else if (ps.onHold > 0 && ps.pending == 0) {
				health = "On Hold";
				onHoldProjects++;
			} else {
				health = "On Track";
				onTrackProjects++;
			}
			projectSummary.add(ps.toMap(health));
		}

		long pendingRdApprovals = countSingle(
				"SELECT count(SR_NO) FROM requirementDocument WHERE RDStatus = 'RD Pending For Approval'");
		long pendingUdApprovals = countSingle(
				"SELECT count(SR_NO) FROM UnderstandingDoc WHERE UDStatus = 'UD Pending For Approval'");

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("totalProjects", byProject.size());
		result.put("onTrackProjects", onTrackProjects);
		result.put("completedProjects", completedProjects);
		result.put("delayedProjects", delayedProjects);
		result.put("onHoldProjects", onHoldProjects);
		result.put("totalTasks", tasks.size());
		result.put("completedTasks", completedTasks);
		result.put("pendingTasks", pendingTasks);
		result.put("onHoldTasks", onHoldTasks);
		result.put("delayedTasks", delayedTasks);
		result.put("pendingDateRequests", pendingDateRequests);
		result.put("pendingRdApprovals", pendingRdApprovals);
		result.put("pendingUdApprovals", pendingUdApprovals);
		result.put("projectSummary", projectSummary);
		return result;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getCharts(MobileUserClaims user) {
		List<DaywiseTask> tasks = loadScopedTasks(user);
		Map<String, Integer> bySuite = new LinkedHashMap<>();
		Map<String, Integer> byTool = new LinkedHashMap<>();
		Map<String, Integer> byManager = new LinkedHashMap<>();
		Map<String, Integer> byTeamLeader = new LinkedHashMap<>();
		Map<String, Integer> byFunction = new LinkedHashMap<>();
		Map<String, Integer> byStatus = new LinkedHashMap<>();

		for (DaywiseTask t : tasks) {
			increment(bySuite, nonEmptyOr(t.getPRODUCTSUIT(), "NA"));
			increment(byTool, nonEmptyOr(t.getPRODUCTTOOL(), "NA"));
			increment(byManager, nonEmptyOr(t.getMANAGER_NAME(), "Unassigned"));
			increment(byTeamLeader, nonEmptyOr(t.getTEAM_LEADER(), "Unassigned"));
			increment(byFunction, nonEmptyOr(t.getFUNCTION_NAME(), "NA"));
			increment(byStatus, nonEmptyOr(t.getSTATUS(), "Pending"));
		}

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("totalTasks", tasks.size());
		result.put("byProductSuite", toBucketList(bySuite));
		result.put("byProductTool", toBucketList(byTool));
		result.put("byManager", toBucketList(byManager));
		result.put("byTeamLeader", toBucketList(byTeamLeader));
		result.put("byFunction", toBucketList(byFunction));
		result.put("byStatus", toBucketList(byStatus));
		return result;
	}

	@Transactional(readOnly = true)
	public List<Map<String, Object>> getDelayedTasks(
			MobileUserClaims user, String customer, String manager,
			String teamLeader, String developer, String functionName) {
		List<DaywiseTask> tasks = loadScopedTasks(user);
		LocalDate today = LocalDate.now();
		List<Map<String, Object>> out = new ArrayList<>();
		for (DaywiseTask t : tasks) {
			String status = trim(t.getSTATUS());
			if ("Completed".equalsIgnoreCase(status) || !isPastDue(t.getEND_DATE(), today)) {
				continue;
			}
			if (!matchesFilter(t.getCUSTOMERNAME(), customer)
					|| !matchesFilter(t.getMANAGER_NAME(), manager)
					|| !matchesFilter(t.getTEAM_LEADER(), teamLeader)
					|| !matchesFilter(t.getDEVELOPER_NAME(), developer)
					|| !matchesFilter(t.getFUNCTION_NAME(), functionName)) {
				continue;
			}
			out.add(toTaskSummaryMap(t));
		}
		return out;
	}

	@Transactional(readOnly = true)
	public List<Map<String, Object>> getOnHoldTasks(
			MobileUserClaims user, String customer, String manager, String teamLeader) {
		List<DaywiseTask> tasks = loadScopedTasks(user);
		List<Map<String, Object>> out = new ArrayList<>();
		for (DaywiseTask t : tasks) {
			String status = trim(t.getSTATUS());
			if (!"On Hold".equalsIgnoreCase(status) && !"Hold".equalsIgnoreCase(status)) {
				continue;
			}
			if (!matchesFilter(t.getCUSTOMERNAME(), customer)
					|| !matchesFilter(t.getMANAGER_NAME(), manager)
					|| !matchesFilter(t.getTEAM_LEADER(), teamLeader)) {
				continue;
			}
			out.add(toTaskSummaryMap(t));
		}
		return out;
	}

	/** Current-date task report for Admin, MD, Project Manager, and Team Lead backed by DaywiseTask. */
	@Transactional(readOnly = true)
	public Map<String, Object> getTodayTaskReport(MobileUserClaims user, String dateBy,
			String status, String developer, String customer, Integer projectId) {
		loginmaster viewer = requireActiveReportViewer(user);
		LocalDate today = LocalDate.now(REPORT_ZONE);
		return buildTaskReport(viewer, user.getCompanyCode(), today, today, "today", dateBy, status,
				developer, customer, projectId);
	}

	/** Date-range task report for Admin, MD, Project Manager, and Team Lead backed by DaywiseTask. */
	@Transactional(readOnly = true)
	public Map<String, Object> getDateRangeTaskReport(MobileUserClaims user, String fromRaw, String toRaw,
			String dateBy, String status, String developer, String customer, Integer projectId) {
		loginmaster viewer = requireActiveReportViewer(user);
		LocalDate from = parseRequiredReportDate(fromRaw, "from");
		LocalDate to = parseRequiredReportDate(toRaw, "to");
		if (from.isAfter(to)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_date_range",
					"from date must not be after to date");
		}
		if (ChronoUnit.DAYS.between(from, to) + 1L > MAX_REPORT_RANGE_DAYS) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_date_range",
					"Date range must not exceed " + MAX_REPORT_RANGE_DAYS + " days");
		}
		return buildTaskReport(viewer, user.getCompanyCode(), from, to, "date-range", dateBy, status,
				developer, customer, projectId);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> getTopPerformers(MobileUserClaims user, int limit) {
		int max = limit <= 0 ? 10 : Math.min(limit, 50);
		List<DaywiseTask> completed = currentSession()
				.createQuery("FROM DaywiseTask WHERE STATUS = 'Completed'")
				.list();
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (DaywiseTask t : completed) {
			String dev = trim(t.getDEVELOPER_NAME());
			if (!dev.isEmpty() && !"NA".equalsIgnoreCase(dev)) {
				counts.put(dev, counts.getOrDefault(dev, 0) + 1);
			}
		}
		List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
		sorted.sort(Map.Entry.comparingByValue(Comparator.reverseOrder()));
		List<Map<String, Object>> out = new ArrayList<>();
		for (int i = 0; i < sorted.size() && i < max; i++) {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("rank", i + 1);
			row.put("name", sorted.get(i).getKey());
			row.put("completedTasks", sorted.get(i).getValue());
			out.add(row);
		}
		return out;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getNotifications(MobileUserClaims user) {
		String fullname = nonEmptyOr(user.getFullname(), user.getUsername());
		String todayDot = LocalDate.now().format(DMY_DOT);

		Query todayTasks = currentSession().createQuery(
				"SELECT count(SR_NO) FROM DaywiseTask WHERE DEVELOPER_NAME = :name AND Assign_date = :today");
		todayTasks.setParameter("name", fullname);
		todayTasks.setParameter("today", todayDot);

		Query pendingCustom = currentSession().createQuery(
				"SELECT count(SR_NO) FROM CustomizationTask WHERE (DEVELOPER_NAME = :name OR TESTER_NAME = :name) "
						+ "AND STATUS IN ('Assigned','Developed','Reopen')");
		pendingCustom.setParameter("name", fullname);

		Query pendingRfp = currentSession().createQuery(
				"SELECT count(SR_NO) FROM ComplianceTask WHERE (DEVELOPER_NAME = :name OR TESTER_NAME = :name) "
						+ "AND STATUS IN ('Assigned','Developed','Reopen')");
		pendingRfp.setParameter("name", fullname);

		Query dateApprovals = currentSession().createQuery(
				"SELECT count(SR_NO) FROM DaywiseTask WHERE updateDate_Status = 'Pending for approval' "
						+ "AND (TEAM_LEADER = :name OR MANAGER_NAME = :name OR ASSIGNBY = :name)");
		dateApprovals.setParameter("name", fullname);

		Map<String, Object> map = new LinkedHashMap<>();
		map.put("todayAssignedTasks", safeLong(todayTasks.uniqueResult()));
		map.put("activeCustomizationTasks", safeLong(pendingCustom.uniqueResult()));
		map.put("activeRfpTasks", safeLong(pendingRfp.uniqueResult()));
		map.put("pendingDateApprovals", safeLong(dateApprovals.uniqueResult()));
		return map;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listAssignTasks(String poNumber, String customerName) {
		StringBuilder hql = new StringBuilder("FROM AssignTaskDetails WHERE 1=1 ");
		if (!trim(poNumber).isEmpty()) {
			hql.append("AND PoNumber = :po ");
		}
		if (!trim(customerName).isEmpty()) {
			hql.append("AND CustomerName = :customer ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!trim(poNumber).isEmpty()) {
			query.setParameter("po", trim(poNumber));
		}
		if (!trim(customerName).isEmpty()) {
			query.setParameter("customer", trim(customerName));
		}
		List<AssignTaskDetails> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (AssignTaskDetails row : rows) {
			out.add(toAssignTaskMap(row));
		}
		return out;
	}

	public Map<String, Object> createAssignTask(Map<String, Object> body, MobileUserClaims user) {
		if (!isPmsManagerOrAdmin(user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only Admin, MD, Head_Projects, or Implementor can record PO handover tasks");
		}
		AssignTaskDetails entity = new AssignTaskDetails();
		entity.setSR_NO(nextId(currentSession(), "AssignTaskDetails", "SR_NO"));
		entity.setPoNumber(reqField(body, "poNumber"));
		entity.setCustomerName(reqField(body, "customerName"));
		entity.setDate(optField(body, "date", LocalDate.now().format(DMY_DASH)));
		entity.setProductLicense(optField(body, "productLicense", "NA"));
		entity.setCustomerImplementorName(optField(body, "customerImplementorName", "NA"));
		entity.setCustomerImplementorContact(optField(body, "customerImplementorContact", "NA"));
		entity.setCustomerImplementorEmail(optField(body, "customerImplementorEmail", "NA"));
		entity.setSalesManagerName(optField(body, "salesManagerName", "NA"));
		entity.setCustomerSPOCName(optField(body, "customerSpocName", "NA"));
		entity.setCustomerSPOCContact(optField(body, "customerSpocContact", "NA"));
		entity.setPaymentTerms(optField(body, "paymentTerms", "NA"));
		entity.setAddRowDetails(optField(body, "addRowDetails", ""));
		entity.setDescription(optField(body, "description", ""));
		currentSession().save(entity);
		return toAssignTaskMap(entity);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listTeamFeedback(MobileUserClaims user) {
		List<TeamFeedback> rows = currentSession()
				.createQuery("FROM TeamFeedback ORDER BY SR_NO DESC")
				.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (TeamFeedback row : rows) {
			out.add(toTeamFeedbackMap(row));
		}
		return out;
	}

	public Map<String, Object> createTeamFeedback(Map<String, Object> body, MobileUserClaims user) {
		TeamFeedback fb = new TeamFeedback();
		fb.setEMP_NAME(reqField(body, "employeeName"));
		fb.setPROJECT_NAME(reqField(body, "projectName"));
		fb.setRATINGS(reqField(body, "ratings"));
		fb.setFEEDBACK(reqField(body, "feedback"));
		fb.setSUGGESTION(optField(body, "suggestion", ""));
		fb.setVIEW(optField(body, "view", "Unread"));
		fb.setSUBMITTED_BY(nonEmptyOr(user.getFullname(), user.getUsername()));
		fb.setSUBMITTED_DATE(LocalDate.now().format(DMY_DASH));
		currentSession().save(fb);
		return toTeamFeedbackMap(fb);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listClientFeedback(String statusFilter) {
		StringBuilder hql = new StringBuilder("FROM ClientFeedback WHERE 1=1 ");
		if (!trim(statusFilter).isEmpty()) {
			hql.append("AND STATUS_OF_GRIEVANCE = :status ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!trim(statusFilter).isEmpty()) {
			query.setParameter("status", trim(statusFilter));
		}
		List<ClientFeedback> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (ClientFeedback row : rows) {
			out.add(toClientFeedbackMap(row));
		}
		return out;
	}

	public Map<String, Object> createClientFeedback(Map<String, Object> body, MobileUserClaims user) {
		ClientFeedback fb = new ClientFeedback();
		fb.setCLIENT_NAME(reqField(body, "clientName"));
		fb.setPROJECT_NAME(reqField(body, "projectName"));
		fb.setFEEDBACK_DATE(optField(body, "feedbackDate", LocalDate.now().format(DMY_DASH)));
		fb.setFEEDBACK_TYPE(optField(body, "feedbackType", "General"));
		fb.setFEEDBACK_DESC(reqField(body, "description"));
		fb.setIMPACT(optField(body, "impact", "Medium"));
		fb.setSTATUS_OF_GRIEVANCE(optField(body, "status", "Open"));
		fb.setASSIGN_TO(optField(body, "assignTo", "Unassigned"));
		fb.setRESOLUTION_DESC(optField(body, "resolutionDesc", ""));
		fb.setFOLLOW_UP_DATE(optField(body, "followUpDate", ""));
		fb.setCLIENT_RESPONSE(optField(body, "clientResponse", ""));
		fb.setVIEW("Unread");
		fb.setSUBMITTED_BY(nonEmptyOr(user.getFullname(), user.getUsername()));
		fb.setSUBMITTED_DATE(LocalDate.now().format(DMY_DASH));
		currentSession().save(fb);
		return toClientFeedbackMap(fb);
	}

	public Map<String, Object> updateClientFeedback(int id, Map<String, Object> body, MobileUserClaims user) {
		ClientFeedback fb = requireEntity(currentSession(), ClientFeedback.class, id, "Client feedback not found");
		String status = optField(body, "status", "");
		if (!status.isEmpty()) {
			fb.setSTATUS_OF_GRIEVANCE(status);
		}
		String assignTo = optField(body, "assignTo", "");
		if (!assignTo.isEmpty()) {
			fb.setASSIGN_TO(assignTo);
		}
		String resolution = optField(body, "resolutionDesc", "");
		if (!resolution.isEmpty()) {
			fb.setRESOLUTION_DESC(resolution);
		}
		String followUp = optField(body, "followUpDate", "");
		if (!followUp.isEmpty()) {
			fb.setFOLLOW_UP_DATE(followUp);
		}
		String clientResponse = optField(body, "clientResponse", "");
		if (!clientResponse.isEmpty()) {
			fb.setCLIENT_RESPONSE(clientResponse);
		}
		fb.setVIEW("Reviewed");
		currentSession().update(fb);
		return toClientFeedbackMap(fb);
	}

	@SuppressWarnings("unchecked")
	private List<DaywiseTask> loadScopedTasks(MobileUserClaims user) {
		StringBuilder hql = new StringBuilder("FROM DaywiseTask ");
		boolean fullAccess = isPmsManagerOrAdmin(user);
		if (!fullAccess) {
			hql.append("WHERE DEVELOPER_NAME = :name OR ASSIGNBY = :name OR TEAM_LEADER = :name "
					+ "OR MANAGER_NAME = :name OR TESTER_NAME = :name ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!fullAccess) {
			query.setParameter("name", nonEmptyOr(user.getFullname(), user.getUsername()));
		}
		return query.list();
	}

	@SuppressWarnings("unchecked")
	private List<ProjectData> loadScopedProjects(MobileUserClaims user) {
		StringBuilder hql = new StringBuilder("FROM ProjectData ");
		boolean fullAccess = isPmsManagerOrAdmin(user);
		if (!fullAccess) {
			hql.append("WHERE SUBMITTEDBY = :name ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!fullAccess) {
			query.setParameter("name", nonEmptyOr(user.getFullname(), user.getUsername()));
		}
		return query.list();
	}

	private long countSingle(String hql) {
		return safeLong(currentSession().createQuery(hql).uniqueResult());
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getTaskChart(MobileUserClaims viewer) {
		loginmaster admin = requireActiveAdmin(viewer);
		String company = trim(admin.getCOMPANY());
		Session session = currentSession();
		List<loginmaster> people = session.createQuery(
				"FROM loginmaster WHERE LOWER(COMPANY) = LOWER(:company)", loginmaster.class)
				.setParameter("company", company).list();
		List<MobileProjectApiState> projects = session.createQuery(
				"FROM MobileProjectApiState WHERE LOWER(company) = LOWER(:company)", MobileProjectApiState.class)
				.setParameter("company", company).list();
		MobileTaskChart chart = new MobileTaskChart(new MobileHierarchyResolver().buildGraph(company, people), projects);
		Map<String, Integer> loginIdByName = new HashMap<>();
		for (loginmaster person : people) {
			String name = chartName(person.getFULL_NAME());
			if (!name.isEmpty()) loginIdByName.merge(name, person.getLOGINID(), (first, second) -> -1);
		}
		TaskCompanyIndex companies = TaskCompanyIndex.load(session);
		chart.addLegacyTeams(session.createQuery("FROM TlMaster", TlMaster.class).list(),
				companies.uniqueActivePeople(company));
		Instant now = Instant.now();

		// Reuse the company ownership evidence behind Today and Date Range before counting a task.
		try (Stream<DaywiseTask> tasks = session.createQuery("FROM DaywiseTask", DaywiseTask.class)
				.setReadOnly(true).setFetchSize(250).stream()) {
			tasks.forEach(task -> {
				if (companies.belongsToCompany(task, company)) {
					MobileTaskApiState state = companies.taskById.get(task.getSR_NO());
					Integer assignee = state == null ? null : state.getAssigneeLoginId();
					if (assignee == null) assignee = loginIdByName.get(chartName(task.getDEVELOPER_NAME()));
					chart.countTask(assignee, chartStatus(task.getSTATUS(), task.getEND_DATE(), now));
				}
				session.evict(task);
			});
		}
		return Map.of(
				"scope", Map.of("kind", "company", "companyCode", viewer.getCompanyCode(), "viewerUsername", admin.getUSERNAME()),
				"company", company, "people", chart.people(), "unassigned", chart.unassigned());
	}

	static String chartStatus(String status, String deadline, Instant now) {
		String label = chartName(status).replace('_', ' ').replace('-', ' ');
		if ("completed".equals(label) || "closed".equals(label) || "done".equals(label)) return "completed";
		if (PAUSED_OR_CANCELLED_TASK_STATUSES.contains(label)) return "other";
		if (chartPastDeadline(deadline, now)) return "delayed";
		return ACTIVE_TASK_STATUSES.contains(label) ? "inProgress" : "other";
	}

	private static boolean chartPastDeadline(String value, Instant now) {
		String deadline = trim(value);
		if (deadline.isEmpty()) return false;
		try {
			return OffsetDateTime.parse(deadline).toInstant().isBefore(now);
		} catch (DateTimeParseException ignored) {
			// Legacy tasks can store an unzoned timestamp or a date without a time.
		}
		if (deadline.contains(" ") || deadline.contains("T")) {
			for (DateTimeFormatter format : LOCAL_DEADLINE_TIMES) {
				try {
					return LocalDateTime.parse(deadline, format).atZone(REPORT_ZONE).toInstant().isBefore(now);
				} catch (DateTimeParseException ignored) {
					// Try the next stored format.
				}
			}
		}
		return isPastDue(deadline, now.atZone(REPORT_ZONE).toLocalDate());
	}

	private static String chartName(String value) {
		return trim(value).toLowerCase(Locale.ROOT);
	}

	private static boolean isPmsManagerOrAdmin(MobileUserClaims user) {
		String role = trim(user.getRole());
		return "Admin".equalsIgnoreCase(role)
				|| "MD".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role)
				|| "Implementor".equalsIgnoreCase(role);
	}

	/** Enforce active Admin role against LOGINMASTER so demoted or deactivated Admins are rejected immediately. */
	loginmaster requireActiveAdmin(MobileUserClaims user) {
		if (!MobileRoleGuard.hasRole(user, "Admin")) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", "Admin role is required");
		}
		loginmaster account = MobileReportingLine.resolveActiveAccount(currentSession(), user);
		if (!MobileReportingLine.isActiveAdmin(account)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", "Active Admin account is required");
		}
		return account;
	}

	/** Enforce active report-viewer role against LOGINMASTER so demoted or deactivated accounts are rejected immediately. */
	loginmaster requireActiveReportViewer(MobileUserClaims user) {
		loginmaster account = MobileReportingLine.resolveActiveAccount(currentSession(), user);
		if (!MobileReportingLine.canViewPmsReports(account)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Active Admin, MD, Project Manager, or Team Lead account is required");
		}
		return account;
	}

	private static boolean matchesFilter(String actual, String expected) {
		String f = trim(expected);
		if (f.isEmpty()) {
			return true;
		}
		return trim(actual).toLowerCase(Locale.ROOT).contains(f.toLowerCase(Locale.ROOT));
	}

	private static boolean isPastDue(String rawDate, LocalDate today) {
		LocalDate parsed = parseFlexibleDate(rawDate);
		return parsed != null && parsed.isBefore(today);
	}

	private static LocalDate parseFlexibleDate(String rawDate) {
		String s = trim(rawDate);
		if (s.isEmpty() || "NA".equalsIgnoreCase(s)) {
			return null;
		}
		if (s.indexOf('T') > 0) {
			try {
				return OffsetDateTime.parse(s).atZoneSameInstant(REPORT_ZONE).toLocalDate();
			} catch (DateTimeParseException ignored) {
				try {
					return LocalDateTime.parse(s).toLocalDate();
				} catch (DateTimeParseException ignoredLocal) {
					// fall back to date prefix formats
				}
			}
		}
		String datePart = s.length() >= 10 ? s.substring(0, 10) : s;
		for (DateTimeFormatter fmt : new DateTimeFormatter[] { YMD_DASH, DMY_DOT, DMY_DASH }) {
			try {
				return LocalDate.parse(datePart, fmt);
			} catch (DateTimeParseException ignored) {
				// try next format
			}
		}
		return null;
	}

	private static LocalDate parseRequiredReportDate(String rawDate, String fieldName) {
		String trimmed = trim(rawDate);
		if (trimmed.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_date_range",
					fieldName + " date is required (expected YYYY-MM-DD or dd.MM.yyyy)");
		}
		LocalDate parsed = parseFlexibleDate(trimmed);
		if (parsed == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_date_range",
					"Invalid " + fieldName + " date format (expected YYYY-MM-DD or dd.MM.yyyy)");
		}
		return parsed;
	}

	private static String normalizeDateBy(String rawDateBy) {
		String key = trim(rawDateBy).toLowerCase(Locale.ROOT);
		if (key.isEmpty() || "assigndate".equals(key) || "assign_date".equals(key)) {
			return "assignDate";
		}
		if ("startdate".equals(key) || "start_date".equals(key)) {
			return "startDate";
		}
		if ("duedate".equals(key) || "enddate".equals(key) || "end_date".equals(key)) {
			return "dueDate";
		}
		if ("updatedate".equals(key) || "taskupdatedate".equals(key)) {
			return "updateDate";
		}
		throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_date_field",
				"dateBy must be assignDate, startDate, dueDate, or updateDate");
	}

	private static String rawDateForField(DaywiseTask task, String canonicalDateBy) {
		switch (canonicalDateBy) {
			case "startDate":
				return task.getSTART_DATE();
			case "dueDate":
				return task.getEND_DATE();
			case "updateDate":
				return task.getTaskUpdateDate();
			case "assignDate":
			default:
				return task.getAssign_date();
		}
	}

	private Map<String, Object> buildTaskReport(loginmaster viewer, String companyCode, LocalDate from, LocalDate to,
			String reportType, String rawDateBy, String statusFilter, String developerFilter,
			String customerFilter, Integer projectId) {
		String canonicalDateBy = normalizeDateBy(rawDateBy);
		String company = trim(viewer.getCOMPANY());
		Session session = currentSession();
		boolean companyScope = MobileReportingLine.isActiveAdmin(viewer)
				|| MobileReportingLine.isActiveMd(viewer);
		TaskCompanyIndex companyIndex = TaskCompanyIndex.load(session);
		Set<Integer> reportees = companyScope ? Set.of() : reporteeIds(session, viewer);
		Map<String, Integer> legacyAssignees = companyScope ? Map.of() : companyIndex.uniqueActivePeople(company);
		List<DaywiseTask> allTasks = companyScope
				? session.createQuery("FROM DaywiseTask ORDER BY SR_NO DESC", DaywiseTask.class).list()
				: loadManagedReportTasks(session, company, reportees, legacyAssignees);

		LocalDate today = LocalDate.now(REPORT_ZONE);
		int completed = 0;
		int pending = 0;
		int onHold = 0;
		int overdueCount = 0;
		List<Map<String, Object>> items = new ArrayList<>();

		for (DaywiseTask task : allTasks) {
			if (!companyIndex.belongsToCompany(task, company)) {
				continue;
			}
			if (!companyScope) {
				MobileTaskApiState state = companyIndex.taskById.get(task.getSR_NO());
				Integer assignee = state == null
						? legacyAssignees.get(MobileTaskChart.chartName(task.getDEVELOPER_NAME()))
						: state.getAssigneeLoginId();
				if (assignee == null || !reportees.contains(assignee)) continue;
			}
			if (projectId != null && !Objects.equals(task.getPROJECT_ID(), projectId)) {
				continue;
			}
			if (!matchesFilter(task.getSTATUS(), statusFilter)
					|| !matchesFilter(task.getDEVELOPER_NAME(), developerFilter)
					|| !matchesFilter(task.getCUSTOMERNAME(), customerFilter)) {
				continue;
			}
			LocalDate taskDate = parseFlexibleDate(rawDateForField(task, canonicalDateBy));
			if (taskDate == null || taskDate.isBefore(from) || taskDate.isAfter(to)) {
				continue;
			}

			String status = trim(task.getSTATUS());
			boolean taskOverdue = false;
			if ("Completed".equalsIgnoreCase(status)) {
				completed++;
			} else if ("On Hold".equalsIgnoreCase(status) || "Hold".equalsIgnoreCase(status)) {
				onHold++;
			} else {
				pending++;
				if (isPastDue(task.getEND_DATE(), today)) {
					overdueCount++;
					taskOverdue = true;
				}
			}
			items.add(toReportTaskMap(task, canonicalDateBy, taskDate, taskOverdue));
		}

		Map<String, Object> summary = new LinkedHashMap<>();
		summary.put("total", items.size());
		summary.put("pending", pending);
		summary.put("completed", completed);
		summary.put("onHold", onHold);
		summary.put("overdue", overdueCount);

		Map<String, Object> report = new LinkedHashMap<>();
		report.put("reportType", reportType);
		report.put("company", company);
		report.put("scope", Map.of("kind", companyScope ? "company" : "managed",
				"viewerUsername", viewer.getUSERNAME(), "companyCode", trim(companyCode)));
		report.put("dateBy", canonicalDateBy);
		report.put("from", from.toString());
		report.put("to", to.toString());
		report.put("total", items.size());
		report.put("summary", summary);
		report.put("items", items);
		return report;
	}

	private Set<Integer> reporteeIds(Session session, loginmaster viewer) {
		List<loginmaster> people = session.createQuery(
				"FROM loginmaster WHERE LOWER(COMPANY) = LOWER(:company)", loginmaster.class)
				.setParameter("company", viewer.getCOMPANY()).list();
		MobileHierarchyResolver.DirectoryGraph graph =
				new MobileHierarchyResolver().buildGraph(viewer.getCOMPANY(), people);
		Set<Integer> reportees = graph.collectSubtree(viewer.getLOGINID());
		Integer manager = graph.managerById.get(viewer.getLOGINID());
		// A reporting cycle containing the viewer cannot establish a valid subordinate scope.
		return manager != null && reportees.contains(manager) ? Set.of() : reportees;
	}

	private List<DaywiseTask> loadManagedReportTasks(Session session, String company,
			Set<Integer> reportees, Map<String, Integer> legacyAssignees) {
		if (reportees.isEmpty()) return List.of();
		List<String> names = new ArrayList<>();
		legacyAssignees.forEach((name, id) -> {
			if (reportees.contains(id)) names.add(name);
		});
		String scope = "EXISTS (SELECT state.taskSrNo FROM MobileTaskApiState state "
				+ "WHERE state.taskSrNo = task.SR_NO AND LOWER(state.company) = LOWER(:company) "
				+ "AND state.assigneeLoginId IN (:reportees))";
		if (!names.isEmpty()) {
			scope += " OR (NOT EXISTS (SELECT state.taskSrNo FROM MobileTaskApiState state "
					+ "WHERE state.taskSrNo = task.SR_NO) AND LOWER(TRIM(task.DEVELOPER_NAME)) IN (:names))";
		}
		org.hibernate.query.Query<DaywiseTask> query = session.createQuery(
				"FROM DaywiseTask task WHERE (" + scope + ") ORDER BY task.SR_NO DESC", DaywiseTask.class)
				.setParameter("company", company).setParameterList("reportees", reportees);
		if (!names.isEmpty()) query.setParameterList("names", names);
		return query.list();
	}

	private static Map<String, Object> toReportTaskMap(DaywiseTask t, String dateBy,
			LocalDate matchedDate, boolean overdue) {
		Map<String, Object> map = toTaskSummaryMap(t);
		map.put("projectId", t.getPROJECT_ID());
		map.put("assignBy", nonEmptyOr(t.getASSIGNBY(), "NA"));
		map.put("assignDate", nonEmptyOr(t.getAssign_date(), ""));
		map.put("taskUpdateDate", nonEmptyOr(t.getTaskUpdateDate(), ""));
		map.put("priority", nonEmptyOr(t.getPRIORITY(), "NA"));
		map.put("remark", nonEmptyOr(t.getREMARK(), ""));
		map.put("matchedDateField", dateBy);
		map.put("matchedDate", matchedDate.toString());
		map.put("overdue", overdue);
		return map;
	}

	private static final class TaskCompanyIndex {
		private static final String AMBIGUOUS = "\u0000AMBIGUOUS";
		private final Map<Integer, MobileTaskApiState> taskById;
		private final Map<Integer, String> projectCompanyById;
		private final Map<Integer, String> projectSubmitterById;
		private final Map<String, String> companyByFullName;
		private final Map<String, loginmaster> uniquePersonByFullName;
		private final Set<String> ambiguousNames;

		private TaskCompanyIndex(Map<Integer, MobileTaskApiState> taskById,
				Map<Integer, String> projectCompanyById,
				Map<Integer, String> projectSubmitterById,
				Map<String, String> companyByFullName,
				Map<String, loginmaster> uniquePersonByFullName, Set<String> ambiguousNames) {
			this.taskById = taskById;
			this.projectCompanyById = projectCompanyById;
			this.projectSubmitterById = projectSubmitterById;
			this.companyByFullName = companyByFullName;
			this.uniquePersonByFullName = uniquePersonByFullName;
			this.ambiguousNames = ambiguousNames;
		}

		static TaskCompanyIndex load(Session session) {
			Map<Integer, MobileTaskApiState> taskMap = new HashMap<>();
			for (MobileTaskApiState state : session.createQuery("FROM MobileTaskApiState", MobileTaskApiState.class).list()) {
				String company = trim(state.getCompany());
				if (!company.isEmpty()) {
					taskMap.put(state.getTaskSrNo(), state);
				}
			}
			Map<Integer, String> projCompanyMap = new HashMap<>();
			for (MobileProjectApiState state : session.createQuery("FROM MobileProjectApiState", MobileProjectApiState.class).list()) {
				String company = trim(state.getCompany());
				if (!company.isEmpty()) {
					projCompanyMap.put(state.getProjectSrNo(), company);
				}
			}
			Map<Integer, String> projSubmitterMap = new HashMap<>();
			for (ProjectData project : session.createQuery("FROM ProjectData", ProjectData.class).list()) {
				String submittedBy = trim(project.getSUBMITTEDBY());
				if (!submittedBy.isEmpty()) {
					projSubmitterMap.put(project.getSR_NO(), submittedBy);
				}
			}
			Map<String, String> employeeCompanyMap = new HashMap<>();
			Map<String, loginmaster> uniquePeople = new HashMap<>();
			Set<String> ambiguous = new java.util.HashSet<>();
			for (loginmaster user : session.createQuery("FROM loginmaster", loginmaster.class).list()) {
				String fullNameKey = trim(user.getFULL_NAME()).toLowerCase(Locale.ROOT);
				String company = trim(user.getCOMPANY());
				if (fullNameKey.isEmpty() || company.isEmpty()) {
					continue;
				}
				employeeCompanyMap.merge(fullNameKey, company,
						(existing, incoming) -> existing.equalsIgnoreCase(incoming) ? existing : AMBIGUOUS);
				String name = MobileTaskChart.chartName(user.getFULL_NAME());
				if (!name.isEmpty() && uniquePeople.putIfAbsent(name, user) != null) ambiguous.add(name);
			}
			return new TaskCompanyIndex(taskMap, projCompanyMap, projSubmitterMap, employeeCompanyMap, uniquePeople, ambiguous);
		}

		Map<String, Integer> uniqueActivePeople(String company) {
			Map<String, Integer> result = new HashMap<>();
			uniquePersonByFullName.forEach((name, person) -> {
				if (!ambiguousNames.contains(name) && MobileReportingLine.isActive(person)
						&& company.equalsIgnoreCase(trim(person.getCOMPANY()))) result.put(name, person.getLOGINID());
			});
			return result;
		}

		boolean belongsToCompany(DaywiseTask task, String company) {
			if (company.isEmpty()) {
				return false;
			}
			MobileTaskApiState mapped = taskById.get(task.getSR_NO());
			if (mapped != null) {
				return company.equalsIgnoreCase(trim(mapped.getCompany()));
			}
			Integer projectId = task.getPROJECT_ID();
			if (projectId != null) {
				String projectCompany = projectCompanyById.get(projectId);
				if (projectCompany != null) {
					return company.equalsIgnoreCase(projectCompany);
				}
				String submitterCompany = uniqueEmployeeCompany(projectSubmitterById.get(projectId));
				if (!submitterCompany.isEmpty()) {
					return company.equalsIgnoreCase(submitterCompany);
				}
			}
			String devCompany = uniqueEmployeeCompany(task.getDEVELOPER_NAME());
			String assignerCompany = uniqueEmployeeCompany(task.getASSIGNBY());
			if (!devCompany.isEmpty() && !assignerCompany.isEmpty() && !devCompany.equalsIgnoreCase(assignerCompany)) {
				return false;
			}
			return company.equalsIgnoreCase(devCompany) || company.equalsIgnoreCase(assignerCompany);
		}

		private String uniqueEmployeeCompany(String fullName) {
			String key = trim(fullName).toLowerCase(Locale.ROOT);
			if (key.isEmpty()) {
				return "";
			}
			String mapped = companyByFullName.get(key);
			return mapped == null || AMBIGUOUS.equals(mapped) ? "" : mapped;
		}
	}

	private static void increment(Map<String, Integer> map, String key) {
		map.put(key, map.getOrDefault(key, 0) + 1);
	}

	private static List<Map<String, Object>> toBucketList(Map<String, Integer> counts) {
		List<Map<String, Object>> list = new ArrayList<>(counts.size());
		for (Map.Entry<String, Integer> entry : counts.entrySet()) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("label", entry.getKey());
			item.put("count", entry.getValue());
			list.add(item);
		}
		return list;
	}

	private static long safeLong(Object val) {
		return val instanceof Number ? ((Number) val).longValue() : 0L;
	}

	private static Map<String, Object> toTaskSummaryMap(DaywiseTask t) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", t.getSR_NO());
		map.put("taskId", nonEmptyOr(t.getTask_ID(), "TASK-" + t.getSR_NO()));
		map.put("customer", nonEmptyOr(t.getCUSTOMERNAME(), "NA"));
		map.put("productSuit", nonEmptyOr(t.getPRODUCTSUIT(), "NA"));
		map.put("productTool", nonEmptyOr(t.getPRODUCTTOOL(), "NA"));
		map.put("functionName", nonEmptyOr(t.getFUNCTION_NAME(), "NA"));
		map.put("module", nonEmptyOr(t.getMODULE_NAME(), "NA"));
		map.put("developer", nonEmptyOr(t.getDEVELOPER_NAME(), "NA"));
		map.put("teamLeader", nonEmptyOr(t.getTEAM_LEADER(), "NA"));
		map.put("manager", nonEmptyOr(t.getMANAGER_NAME(), "NA"));
		map.put("status", nonEmptyOr(t.getSTATUS(), "NA"));
		map.put("startDate", nonEmptyOr(t.getSTART_DATE(), ""));
		map.put("endDate", nonEmptyOr(t.getEND_DATE(), ""));
		return map;
	}

	private static Map<String, Object> toAssignTaskMap(AssignTaskDetails row) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", row.getSR_NO());
		map.put("poNumber", nonEmptyOr(row.getPoNumber(), "NA"));
		map.put("customerName", nonEmptyOr(row.getCustomerName(), "NA"));
		map.put("date", nonEmptyOr(row.getDate(), ""));
		map.put("productLicense", nonEmptyOr(row.getProductLicense(), "NA"));
		map.put("customerImplementorName", nonEmptyOr(row.getCustomerImplementorName(), "NA"));
		map.put("customerImplementorContact", nonEmptyOr(row.getCustomerImplementorContact(), "NA"));
		map.put("customerImplementorEmail", nonEmptyOr(row.getCustomerImplementorEmail(), "NA"));
		map.put("salesManagerName", nonEmptyOr(row.getSalesManagerName(), "NA"));
		map.put("customerSpocName", nonEmptyOr(row.getCustomerSPOCName(), "NA"));
		map.put("customerSpocContact", nonEmptyOr(row.getCustomerSPOCContact(), "NA"));
		map.put("paymentTerms", nonEmptyOr(row.getPaymentTerms(), "NA"));
		map.put("description", nonEmptyOr(row.getDescription(), ""));
		return map;
	}

	private static Map<String, Object> toTeamFeedbackMap(TeamFeedback fb) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", fb.getSR_NO());
		map.put("employeeName", nonEmptyOr(fb.getEMP_NAME(), "NA"));
		map.put("projectName", nonEmptyOr(fb.getPROJECT_NAME(), "NA"));
		map.put("ratings", nonEmptyOr(fb.getRATINGS(), ""));
		map.put("feedback", nonEmptyOr(fb.getFEEDBACK(), ""));
		map.put("suggestion", nonEmptyOr(fb.getSUGGESTION(), ""));
		map.put("view", nonEmptyOr(fb.getVIEW(), "Unread"));
		map.put("submittedBy", nonEmptyOr(fb.getSUBMITTED_BY(), "NA"));
		map.put("submittedDate", nonEmptyOr(fb.getSUBMITTED_DATE(), ""));
		return map;
	}

	private static Map<String, Object> toClientFeedbackMap(ClientFeedback fb) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", fb.getSR_NO());
		map.put("clientName", nonEmptyOr(fb.getCLIENT_NAME(), "NA"));
		map.put("projectName", nonEmptyOr(fb.getPROJECT_NAME(), "NA"));
		map.put("feedbackDate", nonEmptyOr(fb.getFEEDBACK_DATE(), ""));
		map.put("feedbackType", nonEmptyOr(fb.getFEEDBACK_TYPE(), "General"));
		map.put("description", nonEmptyOr(fb.getFEEDBACK_DESC(), ""));
		map.put("impact", nonEmptyOr(fb.getIMPACT(), "Medium"));
		map.put("status", nonEmptyOr(fb.getSTATUS_OF_GRIEVANCE(), "Open"));
		map.put("assignTo", nonEmptyOr(fb.getASSIGN_TO(), "Unassigned"));
		map.put("resolutionDesc", nonEmptyOr(fb.getRESOLUTION_DESC(), ""));
		map.put("followUpDate", nonEmptyOr(fb.getFOLLOW_UP_DATE(), ""));
		map.put("clientResponse", nonEmptyOr(fb.getCLIENT_RESPONSE(), ""));
		map.put("submittedBy", nonEmptyOr(fb.getSUBMITTED_BY(), "NA"));
		map.put("submittedDate", nonEmptyOr(fb.getSUBMITTED_DATE(), ""));
		return map;
	}

	private static final class ProjectStats {
		private final String customer;
		private final String productSuite;
		private final String productTool;
		private int total;
		private int completed;
		private int pending;
		private int delayed;
		private int onHold;

		ProjectStats(String customer, String productSuite, String productTool) {
			this.customer = customer;
			this.productSuite = productSuite;
			this.productTool = productTool;
		}

		Map<String, Object> toMap(String health) {
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("customer", customer);
			map.put("productSuite", productSuite);
			map.put("productTool", productTool);
			map.put("health", health);
			map.put("totalTasks", total);
			map.put("completedTasks", completed);
			map.put("pendingTasks", pending);
			map.put("delayedTasks", delayed);
			map.put("onHoldTasks", onHold);
			return map;
		}
	}
}
