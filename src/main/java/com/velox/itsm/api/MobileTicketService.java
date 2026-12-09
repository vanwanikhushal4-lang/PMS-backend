package com.velox.itsm.api;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.velox.itsm.model.ESCALATION_MASTER;
import com.velox.itsm.model.ESCALATION_MATRIX;
import com.velox.itsm.model.loginmaster;
import com.velox.itsm.model.sla;
import com.velox.itsm.model.sla_master;
import com.velox.itsm.model.ticket;
import com.velox.itsm.model.ticket_activity_log;
import com.velox.itsm.model.ticket_assigned;
import com.velox.itsm.model.ticket_resolved;
import com.velox.itsm.model.ticket_tracking;

/**
 * Queries and updates Helpdesk TICKET and TICKET_TRACKING tables in scm7 for mobile clients.
 */
@Service
@Transactional
public class MobileTicketService {

	private static final DateTimeFormatter TICKET_DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
	private static final DateTimeFormatter TICKET_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");
	private static final DateTimeFormatter ACTIVITY_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss");

	private final SessionFactory sessionFactory;
	private final Path uploadRoot;

	public MobileTicketService(SessionFactory sessionFactory) {
		this(sessionFactory, "C:/SCM");
	}

	@Autowired
	public MobileTicketService(
			SessionFactory sessionFactory,
			@Value("${mobile.upload-dir:C:/SCM}") String uploadDir) {
		this.sessionFactory = sessionFactory;
		this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> listTickets(String statusFilter, MobileUserClaims user) {
		String company = trimOrEmpty(user.getCompany());
		String filter = trimOrEmpty(statusFilter);
		boolean requesterOnly = "User".equalsIgnoreCase(trimOrEmpty(user.getRole()));

		StringBuilder hql = new StringBuilder("FROM ticket WHERE 1=1 ");
		if (!company.isEmpty()) {
			hql.append("AND T_COMPANY = :company ");
		}
		if (requesterOnly) {
			hql.append("AND T_REQUESTER = :username ");
		}
		if (!filter.isEmpty()) {
			hql.append("AND STATUS = :status ");
		}
		hql.append("ORDER BY T_SRNO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) {
			query.setParameter("company", company);
		}
		if (requesterOnly) {
			query.setParameter("username", user.getUsername());
		}
		if (!filter.isEmpty()) {
			query.setParameter("status", filter);
		}
		query.setMaxResults(100);

		List<ticket> rows = query.list();
		List<Map<String, Object>> ticketList = new ArrayList<>(rows.size());
		Map<String, Integer> byStatus = new LinkedHashMap<>();

		for (ticket t : rows) {
			ticketList.add(toTicketMap(t));
			String st = nonEmptyOrDefault(t.getSTATUS(), "Unknown");
			byStatus.put(st, byStatus.getOrDefault(st, 0) + 1);
		}

		Map<String, Object> summary = new LinkedHashMap<>();
		summary.put("total", ticketList.size());
		summary.put("byStatus", byStatus);

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("summary", summary);
		response.put("tickets", ticketList);
		return response;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getTicketDetail(String idOrTicketId, MobileUserClaims user) {
		ticket t = requireAuthorizedTicket(idOrTicketId, user);
		String tid = resolvedTicketId(t);

		Query trackQuery = currentSession().createQuery(
				"FROM ticket_tracking WHERE T_ID = :tid ORDER BY SR_NO DESC");
		trackQuery.setParameter("tid", tid);
		trackQuery.setMaxResults(50);
		List<ticket_tracking> trackingRows = trackQuery.list();

		List<Map<String, Object>> tracking = new ArrayList<>(trackingRows.size());
		for (ticket_tracking tr : trackingRows) {
			tracking.add(toTrackingMap(tr));
		}

		Map<String, Object> detail = toTicketMap(t);
		detail.put("assignment", findAssignmentMap(tid));
		detail.put("resolution", findResolutionMap(tid));
		detail.put("tracking", tracking);
		return detail;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getAssignees(MobileUserClaims user, String search) {
		String company = trimOrEmpty(user.getCompany());
		String term = trimOrEmpty(search).toLowerCase(Locale.ROOT);

		StringBuilder hql = new StringBuilder("FROM loginmaster WHERE 1=1 ");
		if (!company.isEmpty()) {
			hql.append("AND COMPANY = :company ");
		}
		hql.append("ORDER BY FULL_NAME ASC, USERNAME ASC");

		Query query = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) {
			query.setParameter("company", company);
		}
		List<loginmaster> rows = query.list();

		List<Map<String, Object>> engineers = new ArrayList<>();
		Set<String> groups = new LinkedHashSet<>();

		for (loginmaster lm : rows) {
			String role = trimOrEmpty(lm.getROLE_TYPE());
			if ("User".equalsIgnoreCase(role)) {
				continue;
			}
			String username = trimOrEmpty(lm.getUSERNAME());
			String fullname = nonEmptyOrDefault(lm.getFULL_NAME(), username);
			String group = trimOrEmpty(lm.getGROUP_NAME());
			if (!group.isEmpty() && !"NA".equalsIgnoreCase(group)) {
				for (String part : group.split(",")) {
					String g = part.trim();
					if (!g.isEmpty() && !"NA".equalsIgnoreCase(g)) {
						groups.add(g);
					}
				}
			}
			if (!term.isEmpty()) {
				String hay = (username + " " + fullname + " " + role + " " + group).toLowerCase(Locale.ROOT);
				if (!hay.contains(term)) {
					continue;
				}
			}
			Map<String, Object> eng = new LinkedHashMap<>();
			eng.put("username", username);
			eng.put("fullname", fullname);
			eng.put("role", role);
			eng.put("designation", nonEmptyOrDefault(lm.getDESIGNATION(), ""));
			eng.put("email", nonEmptyOrDefault(lm.getEMAIL(), ""));
			eng.put("group", group);
			engineers.add(eng);
		}

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("engineers", engineers);
		response.put("groups", new ArrayList<>(groups));
		return response;
	}

	public Map<String, Object> assignTicket(
			String idOrTicketId, MobileAssignTicketRequest req, MobileUserClaims user) {
		requireStaffRole(user, "Only support staff or coordinators can assign tickets");
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Assignment payload is required");
		}
		ticket t = requireAuthorizedTicket(idOrTicketId, user);
		if ("Closed".equalsIgnoreCase(trimOrEmpty(t.getSTATUS()))) {
			throw new MobileApiException(HttpStatus.CONFLICT, "ticket_closed", "Closed tickets cannot be assigned");
		}

		String assignType = nonEmptyOrDefault(req.getAssignType(), "Engineer");
		boolean toGroup = "Group".equalsIgnoreCase(assignType);
		String targetEngineerKey = trimOrEmpty(req.getAssignedTo());
		String targetGroup = trimOrEmpty(req.getGroup());

		if (!toGroup && targetEngineerKey.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"assignedTo is required when assignType is Engineer");
		}
		if (toGroup && targetGroup.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"group is required when assignType is Group");
		}

		loginmaster engineer = null;
		if (!toGroup) {
			engineer = findCompanyUser(targetEngineerKey, user.getCompany());
			if (engineer == null) {
				throw new MobileApiException(HttpStatus.NOT_FOUND, "assignee_not_found",
						"Target engineer was not found in your company");
			}
		}

		String tid = resolvedTicketId(t);
		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);
		String newStatus = "New".equalsIgnoreCase(trimOrEmpty(t.getSTATUS())) ? "Assigned" : "Re-Assigned";

		if (!trimOrEmpty(req.getPriority()).isEmpty()) {
			t.setPRIORITY(req.getPriority().trim());
		}
		if (!trimOrEmpty(req.getSeverity()).isEmpty()) {
			t.setSEVERITY(req.getSeverity().trim());
		}
		t.setSTATUS(newStatus);
		t.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().update(t);

		ticket_assigned ta = currentSession().get(ticket_assigned.class, tid);
		boolean isNewAssign = ta == null;
		if (isNewAssign) {
			ta = new ticket_assigned();
			ta.setT_ID(tid);
		}
		ta.setT_RAISE_DATE(nonEmptyOrDefault(t.getT_RAISE_TIME(), nonEmptyOrDefault(t.getT_DATE(), activityStr)));
		ta.setT_USER_NAME(nonEmptyOrDefault(t.getT_REQUESTER(), "NA"));
		ta.setT_USER_FULLNAME(nonEmptyOrDefault(t.getT_REQUESTER_FULLNAME(), "NA"));
		ta.setT_COMPANY(nonEmptyOrDefault(t.getT_COMPANY(), "NA"));
		ta.setT_BRANCH(nonEmptyOrDefault(t.getT_BRANCH(), "NA"));
		ta.setT_DEPARTMENT(nonEmptyOrDefault(t.getT_DEPARTMENT(), "NA"));
		ta.setT_USER_EMAIL(nonEmptyOrDefault(t.getT_MAIL(), "NA"));
		ta.setT_USER_PHONE(nonEmptyOrDefault(t.getT_PHONE(), "NA"));
		ta.setT_CATEGORY(nonEmptyOrDefault(t.getT_CATEGORY(), "NA"));
		ta.setT_SUBCATEGORY1(nonEmptyOrDefault(t.getT_SUBCAT1(), "NA"));
		ta.setT_SUBCATEGORY2(nonEmptyOrDefault(t.getT_SUBCAT2(), "NA"));
		ta.setT_SUBJECT(nonEmptyOrDefault(t.getT_SUBJECT(), "NA"));
		ta.setT_DESC(nonEmptyOrDefault(t.getT_DESC(), ""));
		ta.setT_PRIORITY(nonEmptyOrDefault(t.getPRIORITY(), "Medium"));
		ta.setT_SEVERITY(nonEmptyOrDefault(t.getSEVERITY(), "Medium"));
		ta.setT_STATUS(newStatus);
		ta.setT_ASSIGN_DATE(activityStr);
		ta.setT_CURRENT_ACTIVITY_TIME(activityStr);
		ta.setTP_NAME(user.getUsername());
		ta.setTP_FULLNAME(nonEmptyOrDefault(user.getFullname(), user.getUsername()));
		ta.setTP_COMPANY(nonEmptyOrDefault(user.getCompany(), "NA"));
		ta.setT_ASSIGN_TO(toGroup ? "Group" : "Engineer");
		ta.setTP_HOLD_NOTES(nonEmptyOrDefault(req.getNote(), "Assigned via mobile"));

		if (toGroup) {
			ta.setENGINEER_NAME("NA");
			ta.setENGINEER_FULLNAME("NA");
			ta.setENGINEER_COMPANY(nonEmptyOrDefault(user.getCompany(), "NA"));
			ta.setENGINEER_EMAIL("NA");
			ta.setENGINEER_GROUP(targetGroup);
		} else {
			ta.setENGINEER_NAME(trimOrEmpty(engineer.getUSERNAME()));
			ta.setENGINEER_FULLNAME(nonEmptyOrDefault(engineer.getFULL_NAME(), engineer.getUSERNAME()));
			ta.setENGINEER_COMPANY(nonEmptyOrDefault(engineer.getCOMPANY(), nonEmptyOrDefault(user.getCompany(), "NA")));
			ta.setENGINEER_EMAIL(nonEmptyOrDefault(engineer.getEMAIL(), "NA"));
			ta.setENGINEER_GROUP(nonEmptyOrDefault(targetGroup, nonEmptyOrDefault(engineer.getGROUP_NAME(), "NA")));
		}

		if (isNewAssign) {
			currentSession().save(ta);
		} else {
			currentSession().update(ta);
		}

		ensureSlaStarted(t, activityStr);

		String targetLabel = toGroup
				? "Group " + targetGroup
				: nonEmptyOrDefault(engineer.getFULL_NAME(), engineer.getUSERNAME());
		String msg = trimOrEmpty(req.getNote()).isEmpty()
				? newStatus + " to " + targetLabel
				: newStatus + " to " + targetLabel + ": " + trimOrEmpty(req.getNote());
		saveTrackingEntry(t, newStatus, msg, activityStr, user);
		saveActivityLog(t, newStatus, activityStr, msg, trimOrEmpty(req.getNote()), user);

		return getTicketDetail(tid, user);
	}

	public Map<String, Object> resolveOrUpdateTicket(
			String idOrTicketId, MobileResolveTicketRequest req, MobileUserClaims user) {
		requireStaffRole(user, "Only support staff or coordinators can resolve or update ticket status");
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Resolution payload is required");
		}
		ticket t = requireAuthorizedTicket(idOrTicketId, user);
		if ("Closed".equalsIgnoreCase(trimOrEmpty(t.getSTATUS()))) {
			throw new MobileApiException(HttpStatus.CONFLICT, "ticket_closed", "Closed tickets cannot be modified");
		}

		String requestedStatus = trimOrEmpty(req.getStatus());
		String effectiveStatus = requestedStatus.isEmpty() ? "Resolved" : requestedStatus;
		String normalizedLower = effectiveStatus.toLowerCase(Locale.ROOT);
		if (!"resolved".equals(normalizedLower)
				&& !"hold".equals(normalizedLower)
				&& !"work in progress".equals(normalizedLower)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"status must be 'Resolved', 'Hold', or 'Work In Progress'");
		}
		if ("resolved".equals(normalizedLower)) {
			effectiveStatus = "Resolved";
		} else if ("hold".equals(normalizedLower)) {
			effectiveStatus = "Hold";
		} else {
			effectiveStatus = "Work In Progress";
		}

		String solution = trimOrEmpty(req.getSolution());
		if (("Resolved".equals(effectiveStatus) || "Hold".equals(effectiveStatus)) && solution.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"solution/note is required when marking a ticket Resolved or Hold");
		}

		String tid = resolvedTicketId(t);
		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);

		t.setSTATUS(effectiveStatus);
		t.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().update(t);

		ticket_assigned ta = currentSession().get(ticket_assigned.class, tid);
		if (ta != null) {
			ta.setT_STATUS(effectiveStatus);
			ta.setT_CURRENT_ACTIVITY_TIME(activityStr);
			if (!solution.isEmpty()) {
				ta.setTP_HOLD_NOTES(solution);
			}
			currentSession().update(ta);
		}

		if ("Resolved".equals(effectiveStatus)) {
			ticket_resolved tr = currentSession().get(ticket_resolved.class, tid);
			boolean isNewResolved = tr == null;
			if (isNewResolved) {
				tr = new ticket_resolved();
				tr.setT_ID(tid);
			}
			tr.setRAISE_DATE(nonEmptyOrDefault(t.getT_RAISE_TIME(), nonEmptyOrDefault(t.getT_DATE(), activityStr)));
			tr.setASSIGN_DATE(ta == null ? activityStr : nonEmptyOrDefault(ta.getT_ASSIGN_DATE(), activityStr));
			tr.setCURRENT_ACTIVITY_TIME(activityStr);
			tr.setRESOLVED_DATE(activityStr);
			tr.setT_RESOLVED_TIME(activityStr);
			tr.setT_USER_NAME(nonEmptyOrDefault(t.getT_REQUESTER(), "NA"));
			tr.setT_USER_EMAIL(nonEmptyOrDefault(t.getT_MAIL(), "NA"));
			tr.setT_USER_PHONE(nonEmptyOrDefault(t.getT_PHONE(), "NA"));
			tr.setT_USER_COMPANY(nonEmptyOrDefault(t.getT_COMPANY(), "NA"));
			tr.setT_USER_BRANCH(nonEmptyOrDefault(t.getT_BRANCH(), "NA"));
			tr.setT_CATEGORY(nonEmptyOrDefault(t.getT_CATEGORY(), "NA"));
			tr.setT_SUBCATEGORY1(nonEmptyOrDefault(t.getT_SUBCAT1(), "NA"));
			tr.setT_SUBCATEGORY2(nonEmptyOrDefault(t.getT_SUBCAT2(), "NA"));
			tr.setT_SUBJECT(nonEmptyOrDefault(t.getT_SUBJECT(), "NA"));
			tr.setT_DESC(nonEmptyOrDefault(t.getT_DESC(), ""));
			tr.setT_PRIORITY(nonEmptyOrDefault(t.getPRIORITY(), "Medium"));
			tr.setT_SEVERITY(nonEmptyOrDefault(t.getSEVERITY(), "Medium"));
			tr.setT_STATUS("Resolved");
			tr.setTP_NAME(ta == null ? "NA" : nonEmptyOrDefault(ta.getTP_NAME(), "NA"));
			tr.setA_ENGINEER_NAME(ta == null ? user.getUsername() : nonEmptyOrDefault(ta.getENGINEER_NAME(), user.getUsername()));
			tr.setASSIGNED_ENGINEER_FULLNAME(ta == null ? nonEmptyOrDefault(user.getFullname(), user.getUsername())
					: nonEmptyOrDefault(ta.getENGINEER_FULLNAME(), user.getUsername()));
			tr.setRESOLVED_ENGINEER_NAME(user.getUsername());
			tr.setRESOLVED_ENGINEER_FULLNAME(nonEmptyOrDefault(user.getFullname(), user.getUsername()));
			tr.setRESOLVED_ENGINEER_COMPANY(nonEmptyOrDefault(user.getCompany(), "NA"));
			tr.setSOLUTION(solution);
			tr.setCLOSEDBY("NA");
			if (isNewResolved) {
				currentSession().save(tr);
			} else {
				currentSession().update(tr);
			}
		}

		updateSlaOnStatusChange(tid, effectiveStatus, activityStr);
		String trackMsg = solution.isEmpty() ? "Status updated to " + effectiveStatus : effectiveStatus + ": " + solution;
		saveTrackingEntry(t, effectiveStatus, trackMsg, activityStr, user);
		saveActivityLog(t, effectiveStatus, activityStr, "Status updated to " + effectiveStatus, solution, user);

		return getTicketDetail(tid, user);
	}

	public Map<String, Object> closeTicket(
			String idOrTicketId, MobileCloseTicketRequest req, MobileUserClaims user) {
		ticket t = requireAuthorizedTicket(idOrTicketId, user);
		boolean isRequester = trimOrEmpty(user.getUsername()).equalsIgnoreCase(trimOrEmpty(t.getT_REQUESTER()));
		if ("User".equalsIgnoreCase(trimOrEmpty(user.getRole())) && !isRequester) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You are not authorized to close this ticket");
		}
		if ("Closed".equalsIgnoreCase(trimOrEmpty(t.getSTATUS()))) {
			throw new MobileApiException(HttpStatus.CONFLICT, "ticket_closed", "Ticket is already closed");
		}

		String reason = req == null || trimOrEmpty(req.getReason()).isEmpty()
				? "Closed via mobile"
				: trimOrEmpty(req.getReason());
		String tid = resolvedTicketId(t);
		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);

		t.setSTATUS("Closed");
		t.setCLOSE_NOTES(reason);
		t.setT_CLOSEBY(user.getUsername());
		t.setT_CLOSEBY_FULLNAME(nonEmptyOrDefault(user.getFullname(), user.getUsername()));
		t.setT_CLOSEBY_COMPANY(nonEmptyOrDefault(user.getCompany(), "NA"));
		t.setT_CLOSEDATE(activityStr);
		t.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().update(t);

		ticket_assigned ta = currentSession().get(ticket_assigned.class, tid);
		if (ta != null) {
			ta.setT_STATUS("Closed");
			ta.setT_CLOSEBY(user.getUsername());
			ta.setT_CLOSEBY_FULLNAME(nonEmptyOrDefault(user.getFullname(), user.getUsername()));
			ta.setT_CLOSEBY_COMPANY(nonEmptyOrDefault(user.getCompany(), "NA"));
			ta.setT_CLOSEDATE(activityStr);
			ta.setT_CURRENT_ACTIVITY_TIME(activityStr);
			currentSession().update(ta);
		}

		ticket_resolved tr = currentSession().get(ticket_resolved.class, tid);
		if (tr != null) {
			tr.setT_STATUS("Closed");
			tr.setCLOSEDBY(user.getUsername());
			tr.setCLOSEDBY_COMPANY(nonEmptyOrDefault(user.getCompany(), "NA"));
			tr.setCLOSED_DATE(activityStr);
			tr.setCURRENT_ACTIVITY_TIME(activityStr);
			currentSession().update(tr);
		}

		updateSlaOnStatusChange(tid, "Closed", activityStr);
		saveTrackingEntry(t, "Closed", "Ticket closed: " + reason, activityStr, user);
		saveActivityLog(t, "Closed", activityStr, "Ticket closed", reason, user);

		return getTicketDetail(tid, user);
	}

	public Map<String, Object> updateTicketPriority(
			String idOrTicketId, MobileUpdateTicketPriorityRequest req, MobileUserClaims user) {
		requireStaffRole(user, "Only support staff or coordinators can change priority/severity");
		ticket t = requireAuthorizedTicket(idOrTicketId, user);
		if ("Closed".equalsIgnoreCase(trimOrEmpty(t.getSTATUS()))) {
			throw new MobileApiException(HttpStatus.CONFLICT, "ticket_closed",
					"Closed tickets cannot change priority or severity");
		}
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"Priority/severity payload is required");
		}
		String newPriority = trimOrEmpty(req.getPriority());
		String newSeverity = trimOrEmpty(req.getSeverity());
		String reason = trimOrEmpty(req.getReason());
		if (reason.isEmpty() || (newPriority.isEmpty() && newSeverity.isEmpty())) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"reason and at least one of priority or severity are required");
		}

		String oldPriority = nonEmptyOrDefault(t.getPRIORITY(), "NA");
		String oldSeverity = nonEmptyOrDefault(t.getSEVERITY(), "NA");
		String effectivePriority = newPriority.isEmpty() ? oldPriority : newPriority;
		String effectiveSeverity = newSeverity.isEmpty() ? oldSeverity : newSeverity;
		String tid = resolvedTicketId(t);
		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);
		String currentStatus = nonEmptyOrDefault(t.getSTATUS(), "New");

		t.setPRIORITY(effectivePriority);
		t.setSEVERITY(effectiveSeverity);
		t.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().update(t);

		ticket_assigned ta = currentSession().get(ticket_assigned.class, tid);
		if (ta != null) {
			ta.setT_PRIORITY(effectivePriority);
			ta.setT_SEVERITY(effectiveSeverity);
			ta.setT_CURRENT_ACTIVITY_TIME(activityStr);
			currentSession().update(ta);
		}

		sla s = currentSession().get(sla.class, tid);
		if (s != null) {
			s.setPRIORITY(effectivePriority);
			s.setSEVERITY(effectiveSeverity);
			currentSession().update(s);
		}

		String changeSummary = "Priority: " + oldPriority + " -> " + effectivePriority
				+ "; Severity: " + oldSeverity + " -> " + effectiveSeverity;
		saveTrackingEntry(t, currentStatus,
				"Priority/Severity updated (" + changeSummary + "): " + reason, activityStr, user);
		saveActivityLog(t, currentStatus, activityStr, changeSummary, reason, user);

		return getTicketDetail(tid, user);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getTicketActivity(String idOrTicketId, MobileUserClaims user) {
		ticket t = requireAuthorizedTicket(idOrTicketId, user);
		String tid = resolvedTicketId(t);

		Query query = currentSession().createQuery(
				"FROM ticket_activity_log WHERE T_ID = :tid ORDER BY SR_NO DESC");
		query.setParameter("tid", tid);
		List<ticket_activity_log> rows = query.list();

		List<Map<String, Object>> activities = new ArrayList<>(rows.size());
		for (ticket_activity_log log : rows) {
			activities.add(toActivityLogMap(log));
		}

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("ticketId", tid);
		response.put("count", activities.size());
		response.put("activities", activities);
		return response;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getTicketSlaAndEscalation(String idOrTicketId, MobileUserClaims user) {
		ticket t = requireAuthorizedTicket(idOrTicketId, user);
		String tid = resolvedTicketId(t);
		String company = trimOrEmpty(t.getT_COMPANY());
		String priority = trimOrEmpty(t.getPRIORITY());
		String severity = trimOrEmpty(t.getSEVERITY());
		String category = trimOrEmpty(t.getT_CATEGORY());

		sla slaRow = currentSession().get(sla.class, tid);
		Map<String, Object> slaMap = null;
		if (slaRow != null) {
			slaMap = new LinkedHashMap<>();
			slaMap.put("ticketId", slaRow.getTICKET_ID());
			slaMap.put("priority", nonEmptyOrDefault(slaRow.getPRIORITY(), "NA"));
			slaMap.put("severity", nonEmptyOrDefault(slaRow.getSEVERITY(), "NA"));
			slaMap.put("ticketStatus", nonEmptyOrDefault(slaRow.getTICKET_STATUS(), "NA"));
			slaMap.put("slaStatus", nonEmptyOrDefault(slaRow.getSLA_STATUS(), "NA"));
			slaMap.put("slaTime", nonEmptyOrDefault(slaRow.getSLA_TIME(), ""));
			slaMap.put("slaTarget", nonEmptyOrDefault(slaRow.getSLA_TARGET(), ""));
			slaMap.put("startDate", nonEmptyOrDefault(slaRow.getSTART_DATE(), ""));
			slaMap.put("stopDate", nonEmptyOrDefault(slaRow.getSTOP_DATE(), ""));
			slaMap.put("elapsedTime", nonEmptyOrDefault(slaRow.getELAPSED_TIME(), ""));
			slaMap.put("holdDuration", nonEmptyOrDefault(slaRow.getHOLD_DURATION(), ""));
			slaMap.put("actualWorkingTime", nonEmptyOrDefault(slaRow.getActual_Working_Time(), ""));
		}

		sla_master slaRule = findSlaMaster(company, priority, severity);
		Map<String, Object> slaRuleMap = null;
		if (slaRule != null) {
			slaRuleMap = new LinkedHashMap<>();
			slaRuleMap.put("company", nonEmptyOrDefault(slaRule.getCOMPANY(), "NA"));
			slaRuleMap.put("priority", nonEmptyOrDefault(slaRule.getPRIORITY_NAME(), "NA"));
			slaRuleMap.put("severity", nonEmptyOrDefault(slaRule.getSEVERITY_NAME(), "NA"));
			slaRuleMap.put("days", slaRule.getDAYS());
			slaRuleMap.put("hours", slaRule.getHOURS());
			slaRuleMap.put("minutes", slaRule.getMINUTES());
			slaRuleMap.put("seconds", slaRule.getSECONDS());
			slaRuleMap.put("targetDuration", nonEmptyOrDefault(slaRule.getSLA_TARGET_DURATION(), ""));
		}

		List<Map<String, Object>> escalations = new ArrayList<>();
		Query escQ = currentSession().createQuery(
				"FROM ESCALATION_MASTER WHERE COMPANY_NAME = :company AND CATEGORY = :category");
		escQ.setParameter("company", company);
		escQ.setParameter("category", category);
		for (ESCALATION_MASTER em : (List<ESCALATION_MASTER>) escQ.list()) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("source", "ESCALATION_MASTER");
			item.put("branch", nonEmptyOrDefault(em.getBRANCH_NAME(), "ALL"));
			item.put("category", nonEmptyOrDefault(em.getCATEGORY(), "ALL"));
			item.put("ownerName", nonEmptyOrDefault(em.getOWN_NAME(), "NA"));
			item.put("ownerEmail", nonEmptyOrDefault(em.getOWN_EMAIL(), ""));
			item.put("level1Name", nonEmptyOrDefault(em.getES1_NAME(), ""));
			item.put("level1Email", nonEmptyOrDefault(em.getES1_EMAIL(), ""));
			item.put("level2Name", nonEmptyOrDefault(em.getES2_NAME(), ""));
			item.put("level2Email", nonEmptyOrDefault(em.getES2_EMAIL(), ""));
			item.put("level3Name", nonEmptyOrDefault(em.getES3_NAME(), ""));
			item.put("level3Email", nonEmptyOrDefault(em.getES3_EMAIL(), ""));
			escalations.add(item);
		}

		Query matQ = currentSession().createQuery(
				"FROM ESCALATION_MATRIX WHERE COMPANY_NAME = :company AND CATEGORY = :category");
		matQ.setParameter("company", company);
		matQ.setParameter("category", category);
		for (ESCALATION_MATRIX mx : (List<ESCALATION_MATRIX>) matQ.list()) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("source", "ESCALATION_MATRIX");
			item.put("branch", nonEmptyOrDefault(mx.getBRANCH_NAME(), "ALL"));
			item.put("priority", nonEmptyOrDefault(mx.getPRIORITY(), "ALL"));
			item.put("category", nonEmptyOrDefault(mx.getCATEGORY(), "ALL"));
			item.put("ownerName", nonEmptyOrDefault(mx.getOWN_NAME(), "NA"));
			item.put("ownerEmail", nonEmptyOrDefault(mx.getOWN_EMAIL(), ""));
			item.put("level1Name", nonEmptyOrDefault(mx.getES1_NAME(), ""));
			item.put("level1Email", nonEmptyOrDefault(mx.getES1_EMAIL(), ""));
			item.put("level2Name", nonEmptyOrDefault(mx.getES2_NAME(), ""));
			item.put("level2Email", nonEmptyOrDefault(mx.getES2_EMAIL(), ""));
			item.put("level3Name", nonEmptyOrDefault(mx.getES3_NAME(), ""));
			item.put("level3Email", nonEmptyOrDefault(mx.getES3_EMAIL(), ""));
			escalations.add(item);
		}

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("ticket", toTicketMap(t));
		response.put("assignment", findAssignmentMap(tid));
		response.put("resolution", findResolutionMap(tid));
		response.put("sla", slaMap);
		response.put("slaPolicy", slaRuleMap);
		response.put("escalations", escalations);
		return response;
	}

	public Map<String, Object> createTicket(MobileCreateTicketRequest req, MobileUserClaims user) {
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Ticket payload is required");
		}
		String subject = trimOrEmpty(req.getSubject());
		String description = trimOrEmpty(req.getDescription());
		if (subject.isEmpty() || description.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"subject and description are required");
		}

		Integer maxSrNo = (Integer) currentSession()
				.createQuery("SELECT MAX(T_SRNO) FROM ticket")
				.uniqueResult();
		int nextSrNo = maxSrNo == null ? 1 : maxSrNo + 1;
		String tid = "INC-" + nextSrNo;

		LocalDateTime now = LocalDateTime.now();
		String dateStr = now.format(TICKET_DATE_FORMAT);
		String timeStr = now.format(TICKET_TIME_FORMAT);
		String activityStr = now.format(ACTIVITY_FORMAT);

		ticket t = new ticket();
		t.setT_SRNO(nextSrNo);
		t.setT_ID(tid);
		t.setT_DATE(dateStr);
		t.setT_RAISE_TIME(timeStr);
		t.setCURRENT_ACTIVITY_TIME(activityStr);
		t.setT_REQUESTER(user.getUsername());
		t.setT_REQUESTER_FULLNAME(nonEmptyOrDefault(user.getFullname(), user.getUsername()));
		t.setT_COMPANY(nonEmptyOrDefault(user.getCompany(), "NA"));
		t.setT_BRANCH(nonEmptyOrDefault(req.getBranch(), nonEmptyOrDefault(user.getBranch(), "NA")));
		t.setT_DEPARTMENT(nonEmptyOrDefault(req.getDepartment(), nonEmptyOrDefault(user.getDepartment(), "NA")));
		t.setT_CATEGORY(nonEmptyOrDefault(req.getCategory(), "General"));
		t.setT_SUBCAT1(nonEmptyOrDefault(req.getSubCategory1(), "NA"));
		t.setT_SUBCAT2(nonEmptyOrDefault(req.getSubCategory2(), "NA"));
		t.setT_SUBJECT(subject);
		t.setT_DESC(description);
		t.setSTATUS("New");
		t.setPRIORITY(nonEmptyOrDefault(req.getPriority(), "Medium"));
		t.setSEVERITY(nonEmptyOrDefault(req.getSeverity(), "Medium"));
		t.setREQUEST_MODE("Mobile");
		t.setRAISED_BY_USERNAME(user.getUsername());
		t.setRAISED_BY_FULLNAME(nonEmptyOrDefault(user.getFullname(), user.getUsername()));
		t.setRAISED_BY_COMPANY(nonEmptyOrDefault(user.getCompany(), "NA"));
		currentSession().save(t);

		ticket_tracking tr = saveTrackingEntry(t, "New", "Ticket raised from mobile", activityStr, user);
		saveActivityLog(t, "New", activityStr, "Ticket created", "Ticket raised from mobile", user);

		Map<String, Object> result = toTicketMap(t);
		List<Map<String, Object>> tracking = new ArrayList<>(1);
		tracking.add(toTrackingMap(tr));
		result.put("tracking", tracking);
		return result;
	}

	public Map<String, Object> addComment(
			String idOrTicketId, MobileTicketCommentRequest req, MobileUserClaims user) {
		if (req == null || trimOrEmpty(req.getMessage()).isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "message is required");
		}
		ticket t = requireAuthorizedTicket(idOrTicketId, user);
		String message = trimOrEmpty(req.getMessage());
		String requestedStatus = trimOrEmpty(req.getStatus());

		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);
		String effectiveStatus = requestedStatus.isEmpty()
				? nonEmptyOrDefault(t.getSTATUS(), "New")
				: requestedStatus;

		if (!requestedStatus.isEmpty()) {
			t.setSTATUS(effectiveStatus);
		}
		t.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().update(t);

		ticket_tracking tr = saveTrackingEntry(t, effectiveStatus, message, activityStr, user);
		saveActivityLog(t, effectiveStatus, activityStr, "Comment / status update", message, user);
		return toTrackingMap(tr);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listAssignedToMe(String statusFilter, Boolean vipOnly, MobileUserClaims user) {
		requireStaffRole(user, "Only support staff or coordinators can view assigned ticket queues");
		String company = trimOrEmpty(user.getCompany());
		String username = trimOrEmpty(user.getUsername());
		String status = trimOrEmpty(statusFilter);

		StringBuilder assignHql = new StringBuilder(
				"SELECT T_ID FROM ticket_assigned WHERE LOWER(ENGINEER_NAME) = :uname ");
		if (!company.isEmpty()) {
			assignHql.append("AND (ENGINEER_COMPANY = :company OR T_COMPANY = :company) ");
		}
		Query aq = currentSession().createQuery(assignHql.toString());
		aq.setParameter("uname", username.toLowerCase(Locale.ROOT));
		if (!company.isEmpty()) {
			aq.setParameter("company", company);
		}
		List<String> assignedIds = aq.list();
		if (assignedIds.isEmpty()) {
			return new ArrayList<>();
		}

		StringBuilder tHql = new StringBuilder("FROM ticket WHERE T_ID IN (:ids) ");
		if (!status.isEmpty()) {
			tHql.append("AND LOWER(STATUS) = :status ");
		}
		if (Boolean.TRUE.equals(vipOnly)) {
			tHql.append("AND LOWER(VIP_TICKET) = 'yes' ");
		}
		tHql.append("ORDER BY T_SRNO DESC");

		Query tq = currentSession().createQuery(tHql.toString());
		tq.setParameterList("ids", assignedIds);
		if (!status.isEmpty()) {
			tq.setParameter("status", status.toLowerCase(Locale.ROOT));
		}
		tq.setMaxResults(100);
		List<ticket> rows = tq.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (ticket t : rows) {
			items.add(toTicketMap(t));
		}
		return items;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listVipTickets(String statusFilter, MobileUserClaims user) {
		requireStaffRole(user, "Only support staff or coordinators can view VIP ticket queues");
		String company = trimOrEmpty(user.getCompany());
		String status = trimOrEmpty(statusFilter);

		StringBuilder hql = new StringBuilder("FROM ticket WHERE LOWER(VIP_TICKET) = 'yes' ");
		if (!company.isEmpty()) {
			hql.append("AND T_COMPANY = :company ");
		}
		if (!status.isEmpty()) {
			hql.append("AND LOWER(STATUS) = :status ");
		}
		hql.append("ORDER BY T_SRNO DESC");
		Query q = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) {
			q.setParameter("company", company);
		}
		if (!status.isEmpty()) {
			q.setParameter("status", status.toLowerCase(Locale.ROOT));
		}
		q.setMaxResults(100);
		List<ticket> rows = q.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (ticket t : rows) {
			items.add(toTicketMap(t));
		}
		return items;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> getTicketActivityLog(String idOrTicketId, MobileUserClaims user) {
		ticket t = requireAuthorizedTicket(idOrTicketId, user);
		String tid = resolvedTicketId(t);
		Query q = currentSession().createQuery(
				"FROM ticket_activity_log WHERE T_ID = :tid ORDER BY SR_NO DESC");
		q.setParameter("tid", tid);
		q.setMaxResults(50);
		List<ticket_activity_log> rows = q.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (ticket_activity_log log : rows) {
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("id", log.getSR_NO());
			map.put("ticketId", nonEmptyOrDefault(log.getT_ID(), tid));
			map.put("status", nonEmptyOrDefault(log.getSTATUS(), "NA"));
			map.put("priority", nonEmptyOrDefault(log.getPRIORITY(), "NA"));
			map.put("severity", nonEmptyOrDefault(log.getSEVERITY(), "NA"));
			map.put("changedBy", nonEmptyOrDefault(log.getT_CHANGEBY(), "NA"));
			map.put("roleType", nonEmptyOrDefault(log.getROLE_TYPE(), "NA"));
			map.put("dateTime", nonEmptyOrDefault(log.getT_DATETIME(), "NA"));
			map.put("notes1", nonEmptyOrDefault(log.getCHANGE_NOTES1(), ""));
			map.put("notes2", nonEmptyOrDefault(log.getCHANGE_NOTES2(), ""));
			items.add(map);
		}
		return items;
	}

	public Map<String, Object> createTicketOnBehalf(
			String requesterUsername, MobileCreateTicketRequest req, MobileUserClaims actor) {
		requireStaffRole(actor, "Only support staff or coordinators can raise tickets on behalf of users");
		String targetUser = trimOrEmpty(requesterUsername);
		if (targetUser.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"requesterUsername is required");
		}
		loginmaster requester = findCompanyUser(targetUser, actor.getCompany());
		if (requester == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "requester_not_found",
					"Requester was not found in your company");
		}
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Ticket payload is required");
		}
		String subject = trimOrEmpty(req.getSubject());
		String description = trimOrEmpty(req.getDescription());
		if (subject.isEmpty() || description.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"subject and description are required");
		}

		Integer maxSrNo = (Integer) currentSession()
				.createQuery("SELECT MAX(T_SRNO) FROM ticket")
				.uniqueResult();
		int nextSrNo = maxSrNo == null ? 1 : maxSrNo + 1;
		String tid = "INC-" + nextSrNo;

		LocalDateTime now = LocalDateTime.now();
		String dateStr = now.format(TICKET_DATE_FORMAT);
		String timeStr = now.format(TICKET_TIME_FORMAT);
		String activityStr = now.format(ACTIVITY_FORMAT);

		ticket t = new ticket();
		t.setT_SRNO(nextSrNo);
		t.setT_ID(tid);
		t.setT_DATE(dateStr);
		t.setT_RAISE_TIME(timeStr);
		t.setCURRENT_ACTIVITY_TIME(activityStr);
		t.setT_REQUESTER(trimOrEmpty(requester.getUSERNAME()));
		t.setT_REQUESTER_FULLNAME(nonEmptyOrDefault(requester.getFULL_NAME(), requester.getUSERNAME()));
		t.setT_MAIL(nonEmptyOrDefault(requester.getEMAIL(), ""));
		t.setT_PHONE(nonEmptyOrDefault(requester.getPHONE(), ""));
		t.setT_COMPANY(nonEmptyOrDefault(requester.getCOMPANY(), nonEmptyOrDefault(actor.getCompany(), "NA")));
		t.setT_BRANCH(nonEmptyOrDefault(req.getBranch(), nonEmptyOrDefault(requester.getBRANCH(), "NA")));
		t.setT_DEPARTMENT(nonEmptyOrDefault(req.getDepartment(), nonEmptyOrDefault(requester.getDEPARTMENT(), "NA")));
		t.setT_CATEGORY(nonEmptyOrDefault(req.getCategory(), "General"));
		t.setT_SUBCAT1(nonEmptyOrDefault(req.getSubCategory1(), "NA"));
		t.setT_SUBCAT2(nonEmptyOrDefault(req.getSubCategory2(), "NA"));
		t.setT_SUBJECT(subject);
		t.setT_DESC(description);
		t.setSTATUS("New");
		t.setPRIORITY(nonEmptyOrDefault(req.getPriority(), "Medium"));
		t.setSEVERITY(nonEmptyOrDefault(req.getSeverity(), "Medium"));
		t.setVIP_TICKET(nonEmptyOrDefault(requester.getVIP_LOGIN(), "No"));
		t.setREQUEST_MODE("Mobile-OnBehalf");
		t.setRAISED_BY_USERNAME(actor.getUsername());
		t.setRAISED_BY_FULLNAME(nonEmptyOrDefault(actor.getFullname(), actor.getUsername()));
		t.setRAISED_BY_COMPANY(nonEmptyOrDefault(actor.getCompany(), "NA"));
		currentSession().save(t);

		saveTrackingEntry(t, "New", "Ticket raised on behalf of " + t.getT_REQUESTER_FULLNAME(), activityStr, actor);
		return toTicketMap(t);
	}

	public Map<String, Object> reopenTicket(
			String idOrTicketId, MobileCloseTicketRequest req, MobileUserClaims user) {
		ticket t = requireAuthorizedTicket(idOrTicketId, user);
		String currentStatus = trimOrEmpty(t.getSTATUS());
		if (!"Resolved".equalsIgnoreCase(currentStatus) && !"Closed".equalsIgnoreCase(currentStatus)) {
			throw new MobileApiException(HttpStatus.CONFLICT, "invalid_ticket_state",
					"Only Resolved or Closed tickets can be reopened");
		}
		String reason = (req == null || trimOrEmpty(req.getReason()).isEmpty())
				? "Reopened via mobile"
				: trimOrEmpty(req.getReason());
		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);
		String tid = resolvedTicketId(t);

		t.setSTATUS("Re-Open");
		t.setREOPENED_BY_FULLNAME(nonEmptyOrDefault(user.getFullname(), user.getUsername()));
		t.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().update(t);

		ticket_assigned ta = currentSession().get(ticket_assigned.class, tid);
		if (ta != null) {
			ta.setT_STATUS("Re-Open");
			ta.setT_CURRENT_ACTIVITY_TIME(activityStr);
			currentSession().update(ta);
		}
		updateSlaOnStatusChange(tid, "Work In Progress", activityStr);
		saveTrackingEntry(t, "Re-Open", "Ticket reopened: " + reason, activityStr, user);
		saveActivityLog(t, "Re-Open", activityStr, "Ticket reopened", reason, user);
		return getTicketDetail(tid, user);
	}

	public Map<String, Object> uploadTicketAttachment(
			String idOrTicketId, MultipartFile file, MobileUserClaims user) {
		ticket t = requireAuthorizedTicket(idOrTicketId, user);
		if (file == null || file.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_file", "A non-empty file is required");
		}
		String original = trimOrEmpty(file.getOriginalFilename());
		String leaf = Paths.get(original.isEmpty() ? "attachment.bin" : original).getFileName().toString();
		String safeName = resolvedTicketId(t) + "_" + leaf.replaceAll("[^A-Za-z0-9._-]", "_");
		try {
			Files.createDirectories(uploadRoot);
			Path dest = uploadRoot.resolve(safeName).normalize();
			if (!dest.startsWith(uploadRoot)) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_filename", "Invalid file name");
			}
			Files.copy(file.getInputStream(), dest, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException ex) {
			throw new MobileApiException(HttpStatus.INTERNAL_SERVER_ERROR, "file_save_error",
					"Failed to save ticket attachment");
		}
		t.setT_ATTACH_NAME(safeName);
		t.setCURRENT_ACTIVITY_TIME(LocalDateTime.now().format(ACTIVITY_FORMAT));
		currentSession().update(t);
		return toTicketMap(t);
	}

	@Transactional(readOnly = true)
	public MobileDocumentService.MobileFileResource downloadTicketAttachment(
			String idOrTicketId, MobileUserClaims user) {
		ticket t = requireAuthorizedTicket(idOrTicketId, user);
		String stored = trimOrEmpty(t.getT_ATTACH_NAME());
		if (stored.isEmpty() || "NA".equalsIgnoreCase(stored)) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "file_not_found",
					"No attachment is stored for this ticket");
		}
		String leaf = Paths.get(stored).getFileName().toString();
		Path resolved = uploadRoot.resolve(leaf).normalize();
		if (!resolved.startsWith(uploadRoot) || !Files.exists(resolved) || !Files.isRegularFile(resolved)) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "file_not_found",
					"Attachment file not found on server storage");
		}
		try {
			long length = Files.size(resolved);
			InputStreamResource resource = new InputStreamResource(Files.newInputStream(resolved));
			return new MobileDocumentService.MobileFileResource(resolved.getFileName().toString(), length, resource);
		} catch (IOException ex) {
			throw new MobileApiException(HttpStatus.INTERNAL_SERVER_ERROR, "file_read_error",
					"Failed to read ticket attachment");
		}
	}

	private ticket_activity_log saveActivityLog(
			ticket t, String status, String activityDateTime, String note1, String note2, MobileUserClaims user) {
		Integer maxLog = (Integer) currentSession()
				.createQuery("SELECT MAX(SR_NO) FROM ticket_activity_log")
				.uniqueResult();
		int nextLogSr = maxLog == null ? 1 : maxLog + 1;

		ticket_activity_log log = new ticket_activity_log();
		log.setSR_NO(nextLogSr);
		log.setT_ID(resolvedTicketId(t));
		log.setPRIORITY(nonEmptyOrDefault(t.getPRIORITY(), "Medium"));
		log.setSEVERITY(nonEmptyOrDefault(t.getSEVERITY(), "Medium"));
		log.setSTATUS(status);
		log.setT_DATETIME(activityDateTime);
		log.setT_CHANGEBY(user.getUsername());
		log.setT_FULLNAME(nonEmptyOrDefault(user.getFullname(), user.getUsername()));
		log.setROLE_TYPE(nonEmptyOrDefault(user.getRole(), "NA"));
		log.setT_SUBJECT(nonEmptyOrDefault(t.getT_SUBJECT(), "NA"));
		log.setT_DESC(nonEmptyOrDefault(t.getT_DESC(), ""));
		log.setCHANGE_NOTES1(trimOrEmpty(note1));
		log.setCHANGE_NOTES2(trimOrEmpty(note2));
		log.setT_ATTACH_NAME("No File Available");
		log.setT_CATEGORY(nonEmptyOrDefault(t.getT_CATEGORY(), "NA"));
		log.setT_SUB_CATEGORY1(nonEmptyOrDefault(t.getT_SUBCAT1(), "NA"));
		log.setT_SUB_CATEGORY2(nonEmptyOrDefault(t.getT_SUBCAT2(), "NA"));
		log.setT_COMPANY(nonEmptyOrDefault(t.getT_COMPANY(), "NA"));
		log.setT_EMAIL(nonEmptyOrDefault(t.getT_MAIL(), "NA"));
		log.setT_CONTACT_NO(nonEmptyOrDefault(t.getT_PHONE(), "NA"));
		currentSession().save(log);
		return log;
	}

	private ticket_tracking saveTrackingEntry(
			ticket t, String status, String message, String activityDateTime, MobileUserClaims user) {
		Integer maxTrack = (Integer) currentSession()
				.createQuery("SELECT MAX(SR_NO) FROM ticket_tracking")
				.uniqueResult();
		int nextTrackSr = maxTrack == null ? 1 : maxTrack + 1;

		ticket_tracking tr = new ticket_tracking();
		tr.setSR_NO(nextTrackSr);
		tr.setT_ID(resolvedTicketId(t));
		tr.setACTIVITY_DATE(activityDateTime);
		tr.setACTIVITY_DATE_TIME(activityDateTime);
		tr.setACTIVITY_NAME(user.getUsername());
		tr.setACTIVITY_NAME_COMPANY(nonEmptyOrDefault(user.getCompany(), "NA"));
		tr.setCATEGORY(nonEmptyOrDefault(t.getT_CATEGORY(), "NA"));
		tr.setSUBCATEGORY1(nonEmptyOrDefault(t.getT_SUBCAT1(), "NA"));
		tr.setSUBCATEGORY2(nonEmptyOrDefault(t.getT_SUBCAT2(), "NA"));
		tr.setSUBJECT(nonEmptyOrDefault(t.getT_SUBJECT(), "NA"));
		tr.setSTATUS(status);
		tr.setPRIORITY(nonEmptyOrDefault(t.getPRIORITY(), "Medium"));
		tr.setSEVERITY(nonEmptyOrDefault(t.getSEVERITY(), "Medium"));
		tr.setMESSAGE(message);
		tr.setTICKET_RAISED_NAME(nonEmptyOrDefault(t.getT_REQUESTER(), user.getUsername()));
		tr.setTICKET_RAISED_NAME_COMPANY(nonEmptyOrDefault(t.getT_COMPANY(), "NA"));
		currentSession().save(tr);
		return tr;
	}

	@SuppressWarnings("unchecked")
	private ticket requireAuthorizedTicket(String idOrTicketId, MobileUserClaims user) {
		String key = trimOrEmpty(idOrTicketId);
		if (key.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Ticket ID is required");
		}
		ticket found = null;
		if (key.matches("\\d+")) {
			found = currentSession().get(ticket.class, Integer.parseInt(key));
		}
		if (found == null) {
			Query q = currentSession().createQuery("FROM ticket WHERE T_ID = :tid");
			q.setParameter("tid", key);
			q.setMaxResults(1);
			List<ticket> matches = q.list();
			if (!matches.isEmpty()) {
				found = matches.get(0);
			}
		}
		if (found == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "ticket_not_found", "Ticket not found");
		}
		String company = trimOrEmpty(user.getCompany());
		if (!company.isEmpty() && !company.equalsIgnoreCase(trimOrEmpty(found.getT_COMPANY()))) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have access to this ticket");
		}
		if ("User".equalsIgnoreCase(trimOrEmpty(user.getRole()))
				&& !trimOrEmpty(user.getUsername()).equalsIgnoreCase(trimOrEmpty(found.getT_REQUESTER()))) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have access to this ticket");
		}
		return found;
	}

	private static void requireStaffRole(MobileUserClaims user, String message) {
		if ("User".equalsIgnoreCase(trimOrEmpty(user.getRole()))) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", message);
		}
	}

	@SuppressWarnings("unchecked")
	private loginmaster findCompanyUser(String key, String company) {
		String trimmedKey = trimOrEmpty(key);
		StringBuilder hql = new StringBuilder(
				"FROM loginmaster WHERE (LOWER(USERNAME) = :k OR LOWER(FULL_NAME) = :k) ");
		if (!trimOrEmpty(company).isEmpty()) {
			hql.append("AND COMPANY = :company ");
		}
		Query q = currentSession().createQuery(hql.toString());
		q.setParameter("k", trimmedKey.toLowerCase(Locale.ROOT));
		if (!trimOrEmpty(company).isEmpty()) {
			q.setParameter("company", company.trim());
		}
		q.setMaxResults(1);
		List<loginmaster> rows = q.list();
		return rows.isEmpty() ? null : rows.get(0);
	}

	private Map<String, Object> findAssignmentMap(String tid) {
		ticket_assigned ta = currentSession().get(ticket_assigned.class, tid);
		if (ta == null) {
			return null;
		}
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("ticketId", ta.getT_ID());
		map.put("assignToType", nonEmptyOrDefault(ta.getT_ASSIGN_TO(), "Engineer"));
		map.put("engineerUsername", nonEmptyOrDefault(ta.getENGINEER_NAME(), "NA"));
		map.put("engineerName", nonEmptyOrDefault(ta.getENGINEER_FULLNAME(), "NA"));
		map.put("engineerGroup", nonEmptyOrDefault(ta.getENGINEER_GROUP(), "NA"));
		map.put("engineerCompany", nonEmptyOrDefault(ta.getENGINEER_COMPANY(), "NA"));
		map.put("assignedBy", nonEmptyOrDefault(ta.getTP_FULLNAME(), nonEmptyOrDefault(ta.getTP_NAME(), "NA")));
		map.put("assignDate", nonEmptyOrDefault(ta.getT_ASSIGN_DATE(), "NA"));
		map.put("status", nonEmptyOrDefault(ta.getT_STATUS(), "NA"));
		map.put("notes", nonEmptyOrDefault(ta.getTP_HOLD_NOTES(), ""));
		return map;
	}

	private Map<String, Object> findResolutionMap(String tid) {
		ticket_resolved tr = currentSession().get(ticket_resolved.class, tid);
		if (tr == null) {
			return null;
		}
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("ticketId", tr.getT_ID());
		map.put("status", nonEmptyOrDefault(tr.getT_STATUS(), "NA"));
		map.put("solution", nonEmptyOrDefault(tr.getSOLUTION(), ""));
		map.put("resolvedBy", nonEmptyOrDefault(tr.getRESOLVED_ENGINEER_FULLNAME(),
				nonEmptyOrDefault(tr.getRESOLVED_ENGINEER_NAME(), "NA")));
		map.put("resolvedDate", nonEmptyOrDefault(tr.getRESOLVED_DATE(), "NA"));
		map.put("closedBy", nonEmptyOrDefault(tr.getCLOSEDBY(), "NA"));
		map.put("closedDate", nonEmptyOrDefault(tr.getCLOSED_DATE(), "NA"));
		return map;
	}

	@SuppressWarnings("unchecked")
	private sla_master findSlaMaster(String company, String priority, String severity) {
		Query q = currentSession().createQuery(
				"FROM sla_master WHERE COMPANY = :company AND PRIORITY_NAME = :priority AND SEVERITY_NAME = :severity");
		q.setParameter("company", trimOrEmpty(company));
		q.setParameter("priority", trimOrEmpty(priority));
		q.setParameter("severity", trimOrEmpty(severity));
		q.setMaxResults(1);
		List<sla_master> rows = q.list();
		return rows.isEmpty() ? null : rows.get(0);
	}

	private void ensureSlaStarted(ticket t, String nowStr) {
		String tid = resolvedTicketId(t);
		sla existing = currentSession().get(sla.class, tid);
		sla_master rule = findSlaMaster(t.getT_COMPANY(), t.getPRIORITY(), t.getSEVERITY());
		if (existing == null) {
			sla s = new sla();
			s.setTICKET_ID(tid);
			s.setPRIORITY(nonEmptyOrDefault(t.getPRIORITY(), "Medium"));
			s.setSEVERITY(nonEmptyOrDefault(t.getSEVERITY(), "Medium"));
			s.setTICKET_STATUS(nonEmptyOrDefault(t.getSTATUS(), "Assigned"));
			s.setSTART_DATE(nowStr);
			s.setSLA_STATUS("In Progress");
			if (rule != null) {
				s.setSLA_TIME(rule.getDAYS() + "d " + rule.getHOURS() + "h " + rule.getMINUTES() + "m");
				s.setSLA_TARGET(nonEmptyOrDefault(rule.getSLA_TARGET_DURATION(), ""));
			}
			currentSession().save(s);
		} else {
			existing.setPRIORITY(nonEmptyOrDefault(t.getPRIORITY(), existing.getPRIORITY()));
			existing.setSEVERITY(nonEmptyOrDefault(t.getSEVERITY(), existing.getSEVERITY()));
			existing.setTICKET_STATUS(nonEmptyOrDefault(t.getSTATUS(), existing.getTICKET_STATUS()));
			currentSession().update(existing);
		}
	}

	private void updateSlaOnStatusChange(String tid, String newStatus, String nowStr) {
		sla s = currentSession().get(sla.class, tid);
		if (s == null) {
			return;
		}
		s.setTICKET_STATUS(newStatus);
		if ("Resolved".equalsIgnoreCase(newStatus) || "Closed".equalsIgnoreCase(newStatus)) {
			s.setSTOP_DATE(nowStr);
			if (trimOrEmpty(s.getSLA_STATUS()).isEmpty() || "In Progress".equalsIgnoreCase(s.getSLA_STATUS())) {
				s.setSLA_STATUS("Achieved");
			}
		} else if ("Hold".equalsIgnoreCase(newStatus)) {
			s.setHOLD_START_DATE(nowStr);
			s.setSLA_STATUS("On Hold");
		} else if ("Work In Progress".equalsIgnoreCase(newStatus)) {
			if (!trimOrEmpty(s.getHOLD_START_DATE()).isEmpty() && trimOrEmpty(s.getHOLD_END_DATE()).isEmpty()) {
				s.setHOLD_END_DATE(nowStr);
			}
			s.setSLA_STATUS("In Progress");
		}
		currentSession().update(s);
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	private static String resolvedTicketId(ticket t) {
		String tid = trimOrEmpty(t.getT_ID());
		return tid.isEmpty() ? "TICKET-" + t.getT_SRNO() : tid;
	}

	private static Map<String, Object> toTicketMap(ticket t) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", t.getT_SRNO());
		map.put("ticketId", resolvedTicketId(t));
		map.put("subject", nonEmptyOrDefault(t.getT_SUBJECT(), "NA"));
		map.put("description", nonEmptyOrDefault(t.getT_DESC(), ""));
		map.put("status", nonEmptyOrDefault(t.getSTATUS(), "NA"));
		map.put("priority", nonEmptyOrDefault(t.getPRIORITY(), "NA"));
		map.put("severity", nonEmptyOrDefault(t.getSEVERITY(), "NA"));
		map.put("category", nonEmptyOrDefault(t.getT_CATEGORY(), "NA"));
		map.put("subCategory1", nonEmptyOrDefault(t.getT_SUBCAT1(), "NA"));
		map.put("subCategory2", nonEmptyOrDefault(t.getT_SUBCAT2(), "NA"));
		map.put("requester", nonEmptyOrDefault(t.getT_REQUESTER(), "NA"));
		map.put("requesterName", nonEmptyOrDefault(t.getT_REQUESTER_FULLNAME(), "NA"));
		map.put("company", nonEmptyOrDefault(t.getT_COMPANY(), "NA"));
		map.put("branch", nonEmptyOrDefault(t.getT_BRANCH(), "NA"));
		map.put("department", nonEmptyOrDefault(t.getT_DEPARTMENT(), "NA"));
		map.put("date", nonEmptyOrDefault(t.getT_DATE(), "NA"));
		map.put("raiseTime", nonEmptyOrDefault(t.getT_RAISE_TIME(), "NA"));
		map.put("lastActivityTime", nonEmptyOrDefault(t.getCURRENT_ACTIVITY_TIME(), "NA"));
		map.put("requestMode", nonEmptyOrDefault(t.getREQUEST_MODE(), "NA"));
		return map;
	}

	private static Map<String, Object> toTrackingMap(ticket_tracking tr) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", tr.getSR_NO());
		map.put("ticketId", nonEmptyOrDefault(tr.getT_ID(), "NA"));
		map.put("status", nonEmptyOrDefault(tr.getSTATUS(), "NA"));
		map.put("message", nonEmptyOrDefault(tr.getMESSAGE(), ""));
		map.put("actor", nonEmptyOrDefault(tr.getACTIVITY_NAME(), "NA"));
		map.put("activityDate", nonEmptyOrDefault(tr.getACTIVITY_DATE(), "NA"));
		return map;
	}

	private static Map<String, Object> toActivityLogMap(ticket_activity_log log) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", log.getSR_NO());
		map.put("ticketId", nonEmptyOrDefault(log.getT_ID(), "NA"));
		map.put("status", nonEmptyOrDefault(log.getSTATUS(), "NA"));
		map.put("priority", nonEmptyOrDefault(log.getPRIORITY(), "NA"));
		map.put("severity", nonEmptyOrDefault(log.getSEVERITY(), "NA"));
		map.put("actor", nonEmptyOrDefault(log.getT_CHANGEBY(), "NA"));
		map.put("actorName", nonEmptyOrDefault(log.getT_FULLNAME(), "NA"));
		map.put("actorRole", nonEmptyOrDefault(log.getROLE_TYPE(), "NA"));
		map.put("timestamp", nonEmptyOrDefault(log.getT_DATETIME(), "NA"));
		map.put("note1", nonEmptyOrDefault(log.getCHANGE_NOTES1(), ""));
		map.put("note2", nonEmptyOrDefault(log.getCHANGE_NOTES2(), ""));
		map.put("attachment", nonEmptyOrDefault(log.getT_ATTACH_NAME(), ""));
		return map;
	}

	private static String nonEmptyOrDefault(String value, String fallback) {
		return (value == null || value.trim().isEmpty()) ? fallback : value.trim();
	}

	private static String trimOrEmpty(String value) {
		return value == null ? "" : value.trim();
	}
}
