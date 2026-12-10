package com.velox.itsm.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.hibernate.Query;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.outage_master;
import com.velox.itsm.model.ticket;
import com.velox.itsm.model.ticket_assigned;
import com.velox.itsm.model.ticket_tracking;

/**
 * Provides mobile home dashboard summary counts and notification feeds from scm7 tables.
 */
@Service
@Transactional(readOnly = true)
public class MobileDashboardService {

	private final SessionFactory sessionFactory;
	private final MobileOverdueNotificationService overdueNotificationService;

	public MobileDashboardService(SessionFactory sessionFactory,
			MobileOverdueNotificationService overdueNotificationService) {
		this.sessionFactory = sessionFactory;
		this.overdueNotificationService = overdueNotificationService;
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> getDashboardSummary(MobileUserClaims user) {
		String fullname = nonEmptyOrDefault(user.getFullname(), user.getUsername());
		String username = trimOrEmpty(user.getUsername());
		String company = trimOrEmpty(user.getCompany());
		String role = trimOrEmpty(user.getRole());

		long pendingAssignedToMe = countScalar(
				"SELECT COUNT(*) FROM DaywiseTask WHERE DEVELOPER_NAME = :fullname "
						+ "AND (STATUS IS NULL OR LOWER(STATUS) <> 'completed')",
				"fullname", fullname);
		long completedByMe = countScalar(
				"SELECT COUNT(*) FROM DaywiseTask WHERE DEVELOPER_NAME = :fullname "
						+ "AND LOWER(STATUS) = 'completed'",
				"fullname", fullname);
		long assignedByMe = countScalar(
				"SELECT COUNT(*) FROM DaywiseTask WHERE ASSIGNBY = :fullname "
						+ "AND (STATUS IS NULL OR LOWER(STATUS) <> 'completed')",
				"fullname", fullname);
		long pendingDateRequests = countPendingDateRequests(fullname, role);

		Set<String> projectKeys = new LinkedHashSet<>();
		List<Object[]> taskProjects = currentSession()
				.createQuery("SELECT DISTINCT CUSTOMERNAME, PRODUCTSUIT, PRODUCTTOOL FROM DaywiseTask")
				.list();
		for (Object[] row : taskProjects) {
			String key = trimOrEmptyObj(row[0]) + "|" + trimOrEmptyObj(row[1]) + "|" + trimOrEmptyObj(row[2]);
			if (!"||".equals(key)) {
				projectKeys.add(key);
			}
		}
		List<Object[]> pdProjects = currentSession()
				.createQuery("SELECT DISTINCT CUSTOMERNAME, PRODUCTSUIT, PRODUCTTOOL FROM ProjectData")
				.list();
		for (Object[] row : pdProjects) {
			String key = trimOrEmptyObj(row[0]) + "|" + trimOrEmptyObj(row[1]) + "|" + trimOrEmptyObj(row[2]);
			if (!"||".equals(key)) {
				projectKeys.add(key);
			}
		}

		long totalTickets = 0L;
		long openTickets = 0L;
		long resolvedTickets = 0L;
		long closedTickets = 0L;
		Map<String, Long> ticketByStatus = new LinkedHashMap<>();

		StringBuilder ticketHql = new StringBuilder("SELECT STATUS, COUNT(*) FROM ticket WHERE 1=1 ");
		if (!company.isEmpty()) {
			ticketHql.append("AND T_COMPANY = :company ");
		}
		if ("User".equalsIgnoreCase(role)) {
			ticketHql.append("AND T_REQUESTER = :username ");
		}
		ticketHql.append("GROUP BY STATUS");
		Query tq = currentSession().createQuery(ticketHql.toString());
		if (!company.isEmpty()) {
			tq.setParameter("company", company);
		}
		if ("User".equalsIgnoreCase(role)) {
			tq.setParameter("username", username);
		}
		List<Object[]> ticketCounts = tq.list();
		for (Object[] row : ticketCounts) {
			String status = nonEmptyOrDefault(trimOrEmptyObj(row[0]), "Unknown");
			long cnt = row[1] == null ? 0L : ((Number) row[1]).longValue();
			ticketByStatus.put(status, ticketByStatus.getOrDefault(status, 0L) + cnt);
			totalTickets += cnt;
			String lower = status.toLowerCase(Locale.ROOT);
			if ("closed".equals(lower)) {
				closedTickets += cnt;
			} else if ("resolved".equals(lower)) {
				resolvedTickets += cnt;
			} else {
				openTickets += cnt;
			}
		}

		long assignedTicketsToMe = countScalar(
				"SELECT COUNT(*) FROM ticket_assigned WHERE ENGINEER_NAME = :username "
						+ "AND (T_STATUS IS NULL OR LOWER(T_STATUS) NOT IN ('closed', 'resolved'))",
				"username", username);

		long pendingRdApprovals = countScalar(
				"SELECT COUNT(*) FROM requirementDocument WHERE LOWER(RDStatus) = 'rd pending for approval'",
				null, null);
		long pendingUdApprovals = countScalar(
				"SELECT COUNT(*) FROM UnderstandingDoc WHERE LOWER(UDStatus) = 'ud pending for approval'",
				null, null);

		List<Map<String, Object>> outages = listMatchingOutages(user, 10);

		Map<String, Object> tasks = new LinkedHashMap<>();
		tasks.put("pendingAssignedToMe", pendingAssignedToMe);
		tasks.put("completedByMe", completedByMe);
		tasks.put("assignedByMe", assignedByMe);
		tasks.put("pendingDateRequests", pendingDateRequests);

		Map<String, Object> tickets = new LinkedHashMap<>();
		tickets.put("total", totalTickets);
		tickets.put("open", openTickets);
		tickets.put("resolved", resolvedTickets);
		tickets.put("closed", closedTickets);
		tickets.put("assignedToMe", assignedTicketsToMe);
		tickets.put("byStatus", ticketByStatus);

		Map<String, Object> documents = new LinkedHashMap<>();
		documents.put("pendingRequirements", pendingRdApprovals);
		documents.put("pendingUnderstandings", pendingUdApprovals);
		documents.put("canReviewRequirements", isRdReviewer(role));
		documents.put("canReviewUnderstandings", isUdReviewer(role));

		Map<String, Object> notifications = new LinkedHashMap<>();
		notifications.put("activeOutages", outages.size());

		Map<String, Object> userSummary = new LinkedHashMap<>();
		userSummary.put("username", username);
		userSummary.put("fullname", fullname);
		userSummary.put("role", role);
		userSummary.put("company", company);

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("user", userSummary);
		response.put("tasks", tasks);
		response.put("projectsCount", projectKeys.size());
		response.put("tickets", tickets);
		response.put("documents", documents);
		response.put("notifications", notifications);
		return response;
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> getNotifications(MobileUserClaims user, Integer limitParam) {
		int limit = limitParam == null ? 20 : Math.max(1, Math.min(limitParam, 50));
		String fullname = nonEmptyOrDefault(user.getFullname(), user.getUsername());
		String username = trimOrEmpty(user.getUsername());
		String company = trimOrEmpty(user.getCompany());

		List<Map<String, Object>> notifications = new ArrayList<>();

		// 1) Assigned ticket IDs for this user
		Set<String> relatedTicketIds = new LinkedHashSet<>();
		Query assignedQuery = currentSession().createQuery(
				"FROM ticket_assigned WHERE ENGINEER_NAME = :username");
		assignedQuery.setParameter("username", username);
		assignedQuery.setMaxResults(limit);
		for (ticket_assigned ta : (List<ticket_assigned>) assignedQuery.list()) {
			if (!trimOrEmpty(ta.getT_ID()).isEmpty()) {
				relatedTicketIds.add(ta.getT_ID().trim());
			}
		}

		StringBuilder trackHql = new StringBuilder("FROM ticket_tracking WHERE (TICKET_RAISED_NAME = :username ");
		if (!company.isEmpty()) {
			trackHql.append("AND TICKET_RAISED_NAME_COMPANY = :company ");
		}
		trackHql.append(")");
		if (!relatedTicketIds.isEmpty()) {
			trackHql.append(" OR T_ID IN (:tids)");
		}
		trackHql.append(" ORDER BY SR_NO DESC");

		Query trackQ = currentSession().createQuery(trackHql.toString());
		trackQ.setParameter("username", username);
		if (!company.isEmpty()) {
			trackQ.setParameter("company", company);
		}
		if (!relatedTicketIds.isEmpty()) {
			trackQ.setParameterList("tids", relatedTicketIds);
		}
		trackQ.setMaxResults(limit);

		for (ticket_tracking tr : (List<ticket_tracking>) trackQ.list()) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("type", "TICKET");
			item.put("referenceId", nonEmptyOrDefault(tr.getT_ID(), "NA"));
			item.put("title", nonEmptyOrDefault(tr.getSUBJECT(), "Ticket Update"));
			item.put("status", nonEmptyOrDefault(tr.getSTATUS(), "NA"));
			item.put("message", nonEmptyOrDefault(tr.getMESSAGE(), ""));
			item.put("actor", nonEmptyOrDefault(tr.getACTIVITY_NAME(), "NA"));
			item.put("timestamp", nonEmptyOrDefault(tr.getACTIVITY_DATE(), "NA"));
			notifications.add(item);
		}

		// 2) Recent task assignments and pending date revision requests for user
		Query taskQuery = currentSession().createQuery(
				"FROM DaywiseTask WHERE (DEVELOPER_NAME = :fullname "
						+ "OR ((TEAM_LEADER = :fullname OR MANAGER_NAME = :fullname OR ASSIGNBY = :fullname) "
						+ "AND updateDate_Status = 'Pending for approval')) "
						+ "AND (STATUS IS NULL OR LOWER(STATUS) <> 'completed') "
						+ "ORDER BY SR_NO DESC");
		taskQuery.setParameter("fullname", fullname);
		taskQuery.setMaxResults(limit);

		for (DaywiseTask t : (List<DaywiseTask>) taskQuery.list()) {
			boolean hasDateReq = "Pending for approval".equalsIgnoreCase(trimOrEmpty(t.getUpdateDate_Status()));
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("type", hasDateReq ? "DATE_REQUEST" : "TASK");
			item.put("referenceId", t.getSR_NO());
			item.put("taskKey", nonEmptyOrDefault(t.getTask_ID(), "TASK-" + t.getSR_NO()));
			item.put("title", nonEmptyOrDefault(t.getMODULE_NAME(), "Task"));
			item.put("status", hasDateReq ? "Pending for approval" : nonEmptyOrDefault(t.getSTATUS(), "Pending"));
			item.put("message", hasDateReq
					? "Date revision requested by " + nonEmptyOrDefault(t.getDateUpdateBy(), "User")
					: "Assigned by " + nonEmptyOrDefault(t.getASSIGNBY(), "Manager"));
			item.put("actor", hasDateReq
					? nonEmptyOrDefault(t.getDateUpdateBy(), "NA")
					: nonEmptyOrDefault(t.getASSIGNBY(), "NA"));
			item.put("timestamp", hasDateReq
					? nonEmptyOrDefault(t.getUpdateTimeDate(), nonEmptyOrDefault(t.getAssign_date(), "NA"))
					: nonEmptyOrDefault(t.getAssign_date(), "NA"));
			notifications.add(item);
		}
		notifications.addAll(0, overdueNotificationService.listInAppEvents(user, limit));

		if (notifications.size() > limit) {
			notifications = notifications.subList(0, limit);
		}

		List<Map<String, Object>> outages = listMatchingOutages(user, limit);

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("count", notifications.size());
		response.put("outageCount", outages.size());
		response.put("notifications", notifications);
		response.put("outages", outages);
		return response;
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> listMatchingOutages(MobileUserClaims user, int limit) {
		String company = trimOrEmpty(user.getCompany());
		String branch = trimOrEmpty(user.getBranch());
		String department = trimOrEmpty(user.getDepartment());

		Query query = currentSession().createQuery(
				"FROM outage_master WHERE LOWER(VISIBILITY) = 'true' ORDER BY SR_NO DESC");
		query.setMaxResults(50);
		List<outage_master> rows = query.list();

		List<Map<String, Object>> result = new ArrayList<>();
		for (outage_master om : rows) {
			if (!matchesCsvOrAll(company, om.getCOMPANY_NAME())) {
				continue;
			}
			if (!matchesCsvOrAll(branch, om.getBRANCH_NAME())) {
				continue;
			}
			if (!matchesCsvOrAll(department, om.getDEPARTMENT_NAME())) {
				continue;
			}
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("id", om.getSR_NO());
			item.put("company", nonEmptyOrDefault(om.getCOMPANY_NAME(), "ALL"));
			item.put("branch", nonEmptyOrDefault(om.getBRANCH_NAME(), "ALL"));
			item.put("department", nonEmptyOrDefault(om.getDEPARTMENT_NAME(), "ALL"));
			item.put("severity", nonEmptyOrDefault(om.getSEVERITY(), "Info"));
			item.put("message", nonEmptyOrDefault(om.getMESSAGE(), ""));
			item.put("postedBy", nonEmptyOrDefault(om.getUSERNAME(), "Admin"));
			item.put("dateTime", nonEmptyOrDefault(om.getMSG_DATETIME(), ""));
			result.add(item);
			if (result.size() >= limit) {
				break;
			}
		}
		return result;
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> getAdminDashboardSummary() {
		Map<String, Object> counts = new LinkedHashMap<>();
		counts.put("users", countScalar("SELECT COUNT(*) FROM loginmaster", null, null));
		counts.put("adUsers", countScalar("SELECT COUNT(*) FROM AD_USER_MANAGE", null, null));
		counts.put("companies", countScalar("SELECT COUNT(*) FROM companynames", null, null));
		counts.put("branches", countScalar("SELECT COUNT(*) FROM sitenames", null, null));
		counts.put("departments", countScalar("SELECT COUNT(*) FROM departmentnames", null, null));
		counts.put("categories", countScalar("SELECT COUNT(*) FROM categorymaster", null, null));
		counts.put("serviceCatalogueItems", countScalar("SELECT COUNT(*) FROM servicecataloguemaster", null, null));
		counts.put("slaRules", countScalar("SELECT COUNT(*) FROM sla_master", null, null));
		counts.put("outages", countScalar("SELECT COUNT(*) FROM outage_master", null, null));
		counts.put("tickets", countScalar("SELECT COUNT(*) FROM ticket", null, null));
		counts.put("projects", countScalar("SELECT COUNT(*) FROM ProjectData", null, null));

		Map<String, Long> usersByRole = new LinkedHashMap<>();
		List<Object[]> roleRows = currentSession()
				.createQuery("SELECT ROLE_TYPE, COUNT(*) FROM loginmaster GROUP BY ROLE_TYPE ORDER BY COUNT(*) DESC")
				.list();
		for (Object[] row : roleRows) {
			usersByRole.put(nonEmptyOrDefault(trimOrEmptyObj(row[0]), "Unknown"),
					((Number) row[1]).longValue());
		}

		Map<String, Object> summary = new LinkedHashMap<>();
		summary.put("counts", counts);
		summary.put("usersByRole", usersByRole);
		return summary;
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> getHrDashboardSummary(String companyFilter) {
		String company = trimOrEmpty(companyFilter);
		StringBuilder activeHql = new StringBuilder("SELECT COUNT(*) FROM loginmaster WHERE 1=1 ");
		StringBuilder deletedHql = new StringBuilder("SELECT COUNT(*) FROM Deleted_Employees WHERE 1=1 ");
		StringBuilder roleHql = new StringBuilder("SELECT ROLE_TYPE, COUNT(*) FROM loginmaster WHERE 1=1 ");
		if (!company.isEmpty()) {
			activeHql.append("AND LOWER(COMPANY) = :company ");
			deletedHql.append("AND LOWER(COMPANY) = :company ");
			roleHql.append("AND LOWER(COMPANY) = :company ");
		}
		roleHql.append("GROUP BY ROLE_TYPE ORDER BY COUNT(*) DESC");

		long activeEmployees = countWithOptionalCompany(activeHql.toString(), company);
		long deletedEmployees = countWithOptionalCompany(deletedHql.toString(), company);

		Query roleQuery = currentSession().createQuery(roleHql.toString());
		if (!company.isEmpty()) {
			roleQuery.setParameter("company", company.toLowerCase(Locale.ROOT));
		}
		Map<String, Long> byRole = new LinkedHashMap<>();
		for (Object[] row : (List<Object[]>) roleQuery.list()) {
			byRole.put(nonEmptyOrDefault(trimOrEmptyObj(row[0]), "Unknown"),
					((Number) row[1]).longValue());
		}

		Map<String, Object> summary = new LinkedHashMap<>();
		summary.put("company", company.isEmpty() ? "ALL" : company);
		summary.put("activeEmployees", activeEmployees);
		summary.put("archivedEmployees", deletedEmployees);
		summary.put("byRole", byRole);
		return summary;
	}

	private long countWithOptionalCompany(String hql, String company) {
		Query query = currentSession().createQuery(hql);
		if (!company.isEmpty()) {
			query.setParameter("company", company.toLowerCase(Locale.ROOT));
		}
		Number count = (Number) query.uniqueResult();
		return count == null ? 0L : count.longValue();
	}

	private long countPendingDateRequests(String fullname, String role) {
		StringBuilder hql = new StringBuilder(
				"SELECT COUNT(*) FROM DaywiseTask WHERE updateDate_Status = 'Pending for approval' ");
		boolean privileged = isPrivilegedRole(role);
		if (!privileged) {
			hql.append("AND (DEVELOPER_NAME = :fullname OR dateUpdateBy = :fullname "
					+ "OR TEAM_LEADER = :fullname OR MANAGER_NAME = :fullname OR ASSIGNBY = :fullname)");
		}
		Query q = currentSession().createQuery(hql.toString());
		if (!privileged) {
			q.setParameter("fullname", fullname);
		}
		Number n = (Number) q.uniqueResult();
		return n == null ? 0L : n.longValue();
	}

	private long countScalar(String hql, String paramName, String paramValue) {
		Query query = currentSession().createQuery(hql);
		if (paramName != null) {
			query.setParameter(paramName, paramValue);
		}
		Number count = (Number) query.uniqueResult();
		return count == null ? 0L : count.longValue();
	}

	private static boolean matchesCsvOrAll(String userValue, String targetCsv) {
		String target = trimOrEmpty(targetCsv);
		if (target.isEmpty() || "NA".equalsIgnoreCase(target) || "ALL".equalsIgnoreCase(target)) {
			return true;
		}
		if (userValue.isEmpty()) {
			return true;
		}
		for (String part : target.split(",")) {
			String p = part.trim();
			if ("ALL".equalsIgnoreCase(p) || p.equalsIgnoreCase(userValue)) {
				return true;
			}
		}
		return false;
	}

	private static boolean isPrivilegedRole(String role) {
		return "Admin".equalsIgnoreCase(role) || "MD".equalsIgnoreCase(role);
	}

	private static boolean isRdReviewer(String role) {
		return "MD".equalsIgnoreCase(role) || "Admin".equalsIgnoreCase(role);
	}

	private static boolean isUdReviewer(String role) {
		return "MD".equalsIgnoreCase(role) || "Admin".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role);
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	private static String trimOrEmptyObj(Object value) {
		return value == null ? "" : value.toString().trim();
	}

	private static String nonEmptyOrDefault(String value, String fallback) {
		return (value == null || value.trim().isEmpty()) ? fallback : value.trim();
	}

	private static String trimOrEmpty(String value) {
		return value == null ? "" : value.trim();
	}
}
