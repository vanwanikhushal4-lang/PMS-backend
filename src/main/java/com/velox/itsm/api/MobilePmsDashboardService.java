package com.velox.itsm.api;

import static com.velox.itsm.api.MobileAdminSupport.nextId;
import static com.velox.itsm.api.MobileAdminSupport.optField;
import static com.velox.itsm.api.MobileAdminSupport.reqField;
import static com.velox.itsm.api.MobileAdminSupport.requireEntity;
import static com.velox.itsm.api.MobileApiResponses.nonEmptyOr;
import static com.velox.itsm.api.MobileApiResponses.trim;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.hibernate.Query;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.velox.itsm.model.AssignTaskDetails;
import com.velox.itsm.model.ClientFeedback;
import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.TeamFeedback;

/**
 * PMS analytics, delayed/on-hold task tracking, handover tasks, and team/client feedback services.
 */
@Service
@Transactional
public class MobilePmsDashboardService {

	private static final DateTimeFormatter DMY_DASH = DateTimeFormatter.ofPattern("dd-MM-yyyy");
	private static final DateTimeFormatter DMY_DOT = DateTimeFormatter.ofPattern("dd.MM.yyyy");
	private static final DateTimeFormatter YMD_DASH = DateTimeFormatter.ofPattern("yyyy-MM-dd");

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

	private static boolean isPmsManagerOrAdmin(MobileUserClaims user) {
		String role = trim(user.getRole());
		return "Admin".equalsIgnoreCase(role)
				|| "MD".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role)
				|| "Implementor".equalsIgnoreCase(role);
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
		String datePart = s.length() >= 10 ? s.substring(0, 10) : s;
		for (DateTimeFormatter fmt : new DateTimeFormatter[] { DMY_DASH, DMY_DOT, YMD_DASH }) {
			try {
				return LocalDate.parse(datePart, fmt);
			} catch (DateTimeParseException ignored) {
				// try next format
			}
		}
		return null;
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
