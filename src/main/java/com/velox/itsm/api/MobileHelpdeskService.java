package com.velox.itsm.api;

import static com.velox.itsm.api.MobileAdminSupport.nextId;
import static com.velox.itsm.api.MobileAdminSupport.optField;
import static com.velox.itsm.api.MobileAdminSupport.reqField;
import static com.velox.itsm.api.MobileApiResponses.nonEmptyOr;
import static com.velox.itsm.api.MobileApiResponses.trim;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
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

import com.velox.itsm.model.ClientFeedback;
import com.velox.itsm.model.outage_master;
import com.velox.itsm.model.problem_sla;
import com.velox.itsm.model.service_request_sla;
import com.velox.itsm.model.sla;

/**
 * Provides role-scoped Helpdesk dashboards, SLA compliance reports, outage feeds, and feedback APIs.
 */
@Service
@Transactional
public class MobileHelpdeskService {

	private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

	private final SessionFactory sessionFactory;

	public MobileHelpdeskService(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getHelpdeskDashboard(MobileUserClaims user) {
		String company = trim(user.getCompany());
		String username = trim(user.getUsername());
		boolean isEndUser = isEndUserRole(user.getRole());

		Map<String, Long> incidentsByStatus = groupCounts("ticket", "STATUS", "T_COMPANY", "T_REQUESTER",
				company, username, isEndUser);
		Map<String, Long> serviceRequestsByStatus = groupCounts("service_request", "STATUS", "T_COMPANY", "T_REQUESTER",
				company, username, isEndUser);

		Map<String, Object> summary = new LinkedHashMap<>();
		summary.put("role", nonEmptyOr(user.getRole(), ""));
		summary.put("company", company.isEmpty() ? "ALL" : company);
		summary.put("incidentsByStatus", incidentsByStatus);
		summary.put("totalIncidents", sumValues(incidentsByStatus));
		summary.put("serviceRequestsByStatus", serviceRequestsByStatus);
		summary.put("totalServiceRequests", sumValues(serviceRequestsByStatus));
		summary.put("activeOutages", listOutagesForUser(user).size());

		if (!isEndUser) {
			Map<String, Long> problemsByStatus = groupCounts("problem_ticket", "PROBLEM_STATUS", "PT_COMPANY",
					"PT_REQUESTER", company, username, false);
			Map<String, Long> incidentsByPriority = groupCounts("ticket", "PRIORITY", "T_COMPANY", "T_REQUESTER",
					company, username, false);
			Map<String, Long> incidentsByCategory = groupCounts("ticket", "T_CATEGORY", "T_COMPANY", "T_REQUESTER",
					company, username, false);

			long assignedIncidents = countAssigned("ticket_assigned", "ENGINEER_NAME", "T_COMPANY", username, company);
			long assignedProblems = countAssigned("problem_ticket_assigned", "ENGINEER_NAME", "PT_USER_COMPANY", username, company);

			summary.put("problemsByStatus", problemsByStatus);
			summary.put("totalProblems", sumValues(problemsByStatus));
			summary.put("incidentsByPriority", incidentsByPriority);
			summary.put("incidentsByCategory", incidentsByCategory);
			summary.put("assignedIncidents", assignedIncidents);
			summary.put("assignedProblems", assignedProblems);
		}
		return summary;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getSlaReport(String type, String slaStatusFilter, MobileUserClaims user) {
		if (isEndUserRole(user.getRole())) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only support staff or managers can view SLA reports");
		}
		String normalizedType = trim(type).isEmpty() ? "incident" : trim(type).toLowerCase(Locale.ROOT);
		String statusFilter = trim(slaStatusFilter).toLowerCase(Locale.ROOT);
		List<Map<String, Object>> items = new ArrayList<>();
		Map<String, Integer> bySlaStatus = new LinkedHashMap<>();

		if ("sr".equals(normalizedType) || "service-request".equals(normalizedType)) {
			List<service_request_sla> rows = currentSession()
					.createQuery("FROM service_request_sla ORDER BY START_DATE DESC")
					.setMaxResults(150).list();
			for (service_request_sla s : rows) {
				String st = nonEmptyOr(s.getSERVICE_REQUEST_SLA_STATUS(), "Unknown");
				if (!statusFilter.isEmpty() && !st.toLowerCase(Locale.ROOT).equals(statusFilter)) continue;
				bySlaStatus.put(st, bySlaStatus.getOrDefault(st, 0) + 1);
				Map<String, Object> row = new LinkedHashMap<>();
				row.put("ticketId", nonEmptyOr(s.getTICKET_ID(), "NA"));
				row.put("type", "service-request");
				row.put("priority", nonEmptyOr(s.getPRIORITY(), "NA"));
				row.put("severity", nonEmptyOr(s.getSEVERITY(), "NA"));
				row.put("ticketStatus", nonEmptyOr(s.getTICKET_STATUS(), "NA"));
				row.put("slaStatus", st);
				row.put("slaTarget", nonEmptyOr(s.getSERVICE_REQUEST_SLA_TARGET(), ""));
				row.put("startDate", nonEmptyOr(s.getSTART_DATE(), ""));
				row.put("stopDate", nonEmptyOr(s.getSTOP_DATE(), ""));
				items.add(row);
			}
		} else if ("problem".equals(normalizedType)) {
			List<problem_sla> rows = currentSession()
					.createQuery("FROM problem_sla ORDER BY TOTAL_START_TIME DESC")
					.setMaxResults(150).list();
			for (problem_sla s : rows) {
				String st = nonEmptyOr(s.getTOTAL_SLA_STATUS(), "Unknown");
				if (!statusFilter.isEmpty() && !st.toLowerCase(Locale.ROOT).equals(statusFilter)) continue;
				bySlaStatus.put(st, bySlaStatus.getOrDefault(st, 0) + 1);
				Map<String, Object> row = new LinkedHashMap<>();
				row.put("problemId", nonEmptyOr(s.getPT_ID(), "NA"));
				row.put("type", "problem");
				row.put("priority", nonEmptyOr(s.getPRIORITY(), "NA"));
				row.put("severity", nonEmptyOr(s.getSEVERITY(), "NA"));
				row.put("problemStatus", nonEmptyOr(s.getPROBLEM_STATUS(), "NA"));
				row.put("slaStatus", st);
				row.put("rcaSlaStatus", nonEmptyOr(s.getRCA_SLA_STATUS(), ""));
				row.put("fixSlaStatus", nonEmptyOr(s.getFIX_SLA_STATUS(), ""));
				row.put("totalTarget", nonEmptyOr(s.getTOTAL_TARGET(), ""));
				items.add(row);
			}
		} else {
			List<sla> rows = currentSession()
					.createQuery("FROM sla ORDER BY START_DATE DESC")
					.setMaxResults(150).list();
			for (sla s : rows) {
				String st = nonEmptyOr(s.getSLA_STATUS(), "Unknown");
				if (!statusFilter.isEmpty() && !st.toLowerCase(Locale.ROOT).equals(statusFilter)) continue;
				bySlaStatus.put(st, bySlaStatus.getOrDefault(st, 0) + 1);
				Map<String, Object> row = new LinkedHashMap<>();
				row.put("ticketId", nonEmptyOr(s.getTICKET_ID(), "NA"));
				row.put("type", "incident");
				row.put("priority", nonEmptyOr(s.getPRIORITY(), "NA"));
				row.put("severity", nonEmptyOr(s.getSEVERITY(), "NA"));
				row.put("ticketStatus", nonEmptyOr(s.getTICKET_STATUS(), "NA"));
				row.put("slaStatus", st);
				row.put("slaTarget", nonEmptyOr(s.getSLA_TARGET(), ""));
				row.put("startDate", nonEmptyOr(s.getSTART_DATE(), ""));
				row.put("stopDate", nonEmptyOr(s.getSTOP_DATE(), ""));
				items.add(row);
			}
		}

		Map<String, Object> report = new LinkedHashMap<>();
		report.put("type", normalizedType);
		report.put("total", items.size());
		report.put("bySlaStatus", bySlaStatus);
		report.put("items", items);
		return report;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listOutagesForUser(MobileUserClaims user) {
		List<outage_master> rows = currentSession()
				.createQuery("FROM outage_master ORDER BY SR_NO DESC")
				.setMaxResults(50)
				.list();
		String company = trim(user.getCompany());
		String branch = trim(user.getBranch());
		String department = trim(user.getDepartment());

		List<Map<String, Object>> items = new ArrayList<>();
		for (outage_master om : rows) {
			if (!matchesCsvOrAll(company, om.getCOMPANY_NAME())) continue;
			if (!matchesCsvOrAll(branch, om.getBRANCH_NAME())) continue;
			if (!matchesCsvOrAll(department, om.getDEPARTMENT_NAME())) continue;

			Map<String, Object> map = new LinkedHashMap<>();
			map.put("id", om.getSR_NO());
			map.put("company", nonEmptyOr(om.getCOMPANY_NAME(), "All"));
			map.put("branch", nonEmptyOr(om.getBRANCH_NAME(), "All"));
			map.put("department", nonEmptyOr(om.getDEPARTMENT_NAME(), "All"));
			map.put("severity", nonEmptyOr(om.getSEVERITY(), "Info"));
			map.put("message", nonEmptyOr(om.getMESSAGE(), ""));
			map.put("visibility", nonEmptyOr(om.getVISIBILITY(), "All"));
			map.put("postedBy", nonEmptyOr(om.getUSERNAME(), "Admin"));
			map.put("postedAt", nonEmptyOr(om.getMSG_DATETIME(), ""));
			items.add(map);
		}
		return items;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listFeedback(MobileUserClaims user) {
		boolean isEndUser = isEndUserRole(user.getRole());
		StringBuilder hql = new StringBuilder("FROM ClientFeedback WHERE 1=1 ");
		if (isEndUser) {
			hql.append("AND LOWER(SUBMITTED_BY) = :uname ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query q = currentSession().createQuery(hql.toString());
		if (isEndUser) {
			q.setParameter("uname", trim(user.getUsername()).toLowerCase(Locale.ROOT));
		}
		q.setMaxResults(100);
		List<ClientFeedback> rows = q.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (ClientFeedback cf : rows) {
			items.add(toFeedbackMap(cf));
		}
		return items;
	}

	public Map<String, Object> submitFeedback(Map<String, Object> body, MobileUserClaims user) {
		String description = reqField(body, "description");
		String today = LocalDate.now().format(DATE_FORMAT);

		ClientFeedback cf = new ClientFeedback();
		cf.setSR_NO(nextId(currentSession(), "ClientFeedback", "SR_NO"));
		cf.setCLIENT_NAME(optField(body, "clientName", nonEmptyOr(user.getCompany(), "NA")));
		cf.setPROJECT_NAME(optField(body, "projectName", "Helpdesk"));
		cf.setFEEDBACK_DATE(optField(body, "feedbackDate", today));
		cf.setFEEDBACK_TYPE(optField(body, "feedbackType", "General"));
		cf.setFEEDBACK_DESC(description);
		cf.setIMPACT(optField(body, "impact", "Medium"));
		cf.setSTATUS_OF_GRIEVANCE(optField(body, "status", "Open"));
		cf.setASSIGN_TO(optField(body, "assignTo", ""));
		cf.setRESOLUTION_DESC(optField(body, "resolutionDesc", ""));
		cf.setFOLLOW_UP_DATE(optField(body, "followUpDate", ""));
		cf.setCLIENT_RESPONSE(optField(body, "clientResponse", ""));
		cf.setVIEW("Yes");
		cf.setSUBMITTED_BY(user.getUsername());
		cf.setSUBMITTED_DATE(today);
		currentSession().save(cf);
		return toFeedbackMap(cf);
	}

	// ---- Helpers ----

	@SuppressWarnings("unchecked")
	private Map<String, Long> groupCounts(String entity, String groupField, String companyField,
			String requesterField, String company, String username, boolean requesterOnly) {
		StringBuilder hql = new StringBuilder("SELECT ").append(groupField).append(", COUNT(*) FROM ")
				.append(entity).append(" WHERE 1=1 ");
		if (!company.isEmpty()) hql.append("AND ").append(companyField).append(" = :company ");
		if (requesterOnly) hql.append("AND ").append(requesterField).append(" = :username ");
		hql.append("GROUP BY ").append(groupField);
		Query q = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) q.setParameter("company", company);
		if (requesterOnly) q.setParameter("username", username);

		Map<String, Long> map = new LinkedHashMap<>();
		for (Object[] row : (List<Object[]>) q.list()) {
			String key = nonEmptyOr(row[0] == null ? "" : row[0].toString(), "Unknown");
			long count = ((Number) row[1]).longValue();
			map.put(key, map.getOrDefault(key, 0L) + count);
		}
		return map;
	}

	private long countAssigned(String entity, String engField, String companyField, String username, String company) {
		StringBuilder hql = new StringBuilder("SELECT COUNT(*) FROM ").append(entity)
				.append(" WHERE LOWER(").append(engField).append(") = :uname ");
		if (!company.isEmpty()) hql.append("AND ").append(companyField).append(" = :company ");
		Query q = currentSession().createQuery(hql.toString());
		q.setParameter("uname", username.toLowerCase(Locale.ROOT));
		if (!company.isEmpty()) q.setParameter("company", company);
		Number n = (Number) q.uniqueResult();
		return n == null ? 0L : n.longValue();
	}

	private static long sumValues(Map<String, Long> map) {
		long total = 0L;
		for (Long v : map.values()) {
			if (v != null) total += v;
		}
		return total;
	}

	private static boolean isEndUserRole(String role) {
		String r = trim(role);
		return "User".equalsIgnoreCase(r) || "Employee".equalsIgnoreCase(r);
	}

	private static boolean matchesCsvOrAll(String userValue, String targetCsv) {
		String target = trim(targetCsv);
		if (target.isEmpty() || "NA".equalsIgnoreCase(target) || "ALL".equalsIgnoreCase(target)) return true;
		if (userValue.isEmpty()) return true;
		for (String part : target.split(",")) {
			String p = part.trim();
			if ("ALL".equalsIgnoreCase(p) || p.equalsIgnoreCase(userValue)) return true;
		}
		return false;
	}

	private static Map<String, Object> toFeedbackMap(ClientFeedback cf) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", cf.getSR_NO());
		map.put("clientName", nonEmptyOr(cf.getCLIENT_NAME(), ""));
		map.put("projectName", nonEmptyOr(cf.getPROJECT_NAME(), ""));
		map.put("feedbackType", nonEmptyOr(cf.getFEEDBACK_TYPE(), ""));
		map.put("description", nonEmptyOr(cf.getFEEDBACK_DESC(), ""));
		map.put("impact", nonEmptyOr(cf.getIMPACT(), ""));
		map.put("status", nonEmptyOr(cf.getSTATUS_OF_GRIEVANCE(), ""));
		map.put("submittedBy", nonEmptyOr(cf.getSUBMITTED_BY(), ""));
		map.put("submittedDate", nonEmptyOr(cf.getSUBMITTED_DATE(), ""));
		return map;
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}
}
