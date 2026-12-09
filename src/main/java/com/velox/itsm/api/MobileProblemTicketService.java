package com.velox.itsm.api;

import static com.velox.itsm.api.MobileAdminSupport.nextId;
import static com.velox.itsm.api.MobileAdminSupport.optField;
import static com.velox.itsm.api.MobileAdminSupport.reqField;
import static com.velox.itsm.api.MobileApiResponses.nonEmptyOr;
import static com.velox.itsm.api.MobileApiResponses.trim;

import java.time.LocalDateTime;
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

import com.velox.itsm.model.loginmaster;
import com.velox.itsm.model.problem_sla;
import com.velox.itsm.model.problem_ticket;
import com.velox.itsm.model.problem_ticket_assigned;
import com.velox.itsm.model.problem_ticket_resolved;
import com.velox.itsm.model.problem_ticket_tracking;

/**
 * Manages Helpdesk Problem Tickets: creation, assignment, RCA, Fix In Process, resolution, closure, and SLA.
 */
@Service
@Transactional
public class MobileProblemTicketService {

	private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
	private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");
	private static final DateTimeFormatter ACTIVITY_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss");

	private final SessionFactory sessionFactory;

	public MobileProblemTicketService(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listProblems(
			String statusFilter, Boolean assignedToMe, MobileUserClaims user) {
		requireStaffRole(user);
		String company = trim(user.getCompany());
		String status = trim(statusFilter);

		if (Boolean.TRUE.equals(assignedToMe)) {
			StringBuilder ahql = new StringBuilder(
					"SELECT PT_ID FROM problem_ticket_assigned WHERE LOWER(ENGINEER_NAME) = :uname ");
			if (!company.isEmpty()) {
				ahql.append("AND (PT_ENGINEER_COMPANY = :company OR PT_USER_COMPANY = :company) ");
			}
			Query aq = currentSession().createQuery(ahql.toString());
			aq.setParameter("uname", trim(user.getUsername()).toLowerCase(Locale.ROOT));
			if (!company.isEmpty()) {
				aq.setParameter("company", company);
			}
			List<String> ids = aq.list();
			if (ids.isEmpty()) {
				return new ArrayList<>();
			}
			StringBuilder hql = new StringBuilder("FROM problem_ticket WHERE PT_ID IN (:ids) ");
			if (!status.isEmpty()) hql.append("AND LOWER(PROBLEM_STATUS) = :status ");
			hql.append("ORDER BY PT_SRNO DESC");
			Query q = currentSession().createQuery(hql.toString());
			q.setParameterList("ids", ids);
			if (!status.isEmpty()) q.setParameter("status", status.toLowerCase(Locale.ROOT));
			q.setMaxResults(100);
			return toProblemMaps(q.list());
		}

		StringBuilder hql = new StringBuilder("FROM problem_ticket WHERE 1=1 ");
		if (!company.isEmpty()) hql.append("AND PT_COMPANY = :company ");
		if (!status.isEmpty()) hql.append("AND LOWER(PROBLEM_STATUS) = :status ");
		hql.append("ORDER BY PT_SRNO DESC");

		Query q = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) q.setParameter("company", company);
		if (!status.isEmpty()) q.setParameter("status", status.toLowerCase(Locale.ROOT));
		q.setMaxResults(100);
		return toProblemMaps(q.list());
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getProblemDetail(String idOrPtId, MobileUserClaims user) {
		requireStaffRole(user);
		problem_ticket pt = requireAuthorizedProblem(idOrPtId, user);
		String ptId = resolvedPtId(pt);

		Query tq = currentSession().createQuery(
				"FROM problem_ticket_tracking WHERE PT_ID = :ptId ORDER BY SR_NO DESC");
		tq.setParameter("ptId", ptId);
		tq.setMaxResults(50);
		List<problem_ticket_tracking> rows = tq.list();
		List<Map<String, Object>> tracking = new ArrayList<>(rows.size());
		for (problem_ticket_tracking tr : rows) {
			tracking.add(toTrackingMap(tr));
		}

		Map<String, Object> detail = toProblemMap(pt);
		detail.put("assignment", findAssignmentMap(ptId));
		detail.put("resolution", findResolutionMap(ptId));
		detail.put("tracking", tracking);
		return detail;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getProblemSla(String idOrPtId, MobileUserClaims user) {
		requireStaffRole(user);
		problem_ticket pt = requireAuthorizedProblem(idOrPtId, user);
		String ptId = resolvedPtId(pt);
		problem_sla sla = currentSession().get(problem_sla.class, ptId);
		Map<String, Object> slaMap = null;
		if (sla != null) {
			slaMap = new LinkedHashMap<>();
			slaMap.put("problemId", nonEmptyOr(sla.getPT_ID(), ptId));
			slaMap.put("status", nonEmptyOr(sla.getPROBLEM_STATUS(), "NA"));
			slaMap.put("rcaTarget", nonEmptyOr(sla.getRCA_TARGET(), ""));
			slaMap.put("rcaSlaStatus", nonEmptyOr(sla.getRCA_SLA_STATUS(), ""));
			slaMap.put("rcaStartTime", nonEmptyOr(sla.getRCA_START_TIME(), ""));
			slaMap.put("rcaEndTime", nonEmptyOr(sla.getRCA_END_TIME(), ""));
			slaMap.put("fixTarget", nonEmptyOr(sla.getFIX_TARGET(), ""));
			slaMap.put("fixSlaStatus", nonEmptyOr(sla.getFIX_SLA_STATUS(), ""));
			slaMap.put("totalTarget", nonEmptyOr(sla.getTOTAL_TARGET(), ""));
			slaMap.put("totalSlaStatus", nonEmptyOr(sla.getTOTAL_SLA_STATUS(), ""));
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("problem", toProblemMap(pt));
		res.put("sla", slaMap);
		return res;
	}

	public Map<String, Object> createProblem(Map<String, Object> body, MobileUserClaims user) {
		requireStaffRole(user);
		if (body == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Problem payload is required");
		}
		String subject = reqField(body, "subject");
		String description = reqField(body, "description");
		int nextSrNo = nextId(currentSession(), "problem_ticket", "PT_SRNO");
		String ptId = "PRB-" + nextSrNo;

		LocalDateTime now = LocalDateTime.now();
		String dateStr = now.format(DATE_FORMAT);
		String timeStr = now.format(TIME_FORMAT);
		String activityStr = now.format(ACTIVITY_FORMAT);

		problem_ticket pt = new problem_ticket();
		pt.setPT_SRNO(nextSrNo);
		pt.setPT_ID(ptId);
		pt.setPT_DATE(dateStr);
		pt.setPT_RAISE_TIME(timeStr);
		pt.setCURRENT_ACTIVITY_TIME(activityStr);
		pt.setPT_REQUESTER(user.getUsername());
		pt.setPT_REQUESTER_FULLNAME(nonEmptyOr(user.getFullname(), user.getUsername()));
		pt.setPT_COMPANY(nonEmptyOr(user.getCompany(), "NA"));
		pt.setPT_BRANCH(optField(body, "branch", nonEmptyOr(user.getBranch(), "NA")));
		pt.setPT_DEPARTMENT(optField(body, "department", nonEmptyOr(user.getDepartment(), "NA")));
		pt.setT_PROBLEM_CATEGORY(optField(body, "category", "General"));
		pt.setT_PROBLEM_SUBCAT1(optField(body, "subCategory1", "NA"));
		pt.setT_PROBLEM_SUBCAT2(optField(body, "subCategory2", "NA"));
		pt.setPT_SUBJECT(subject);
		pt.setPT_DESC(description);
		pt.setATTACHED_INCIDENTS(optField(body, "attachedIncidents", ""));
		pt.setPROBLEM_STATUS("New");
		pt.setPRIORITY(optField(body, "priority", "Medium"));
		pt.setSEVERITY(optField(body, "severity", "Medium"));
		pt.setREQUEST_MODE("Mobile");
		currentSession().save(pt);

		saveTracking(pt, "New", "Problem ticket raised from mobile", activityStr, user);
		return toProblemMap(pt);
	}

	public Map<String, Object> assignProblem(
			String idOrPtId, MobileAssignTicketRequest req, MobileUserClaims user) {
		requireStaffRole(user);
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Assignment payload is required");
		}
		problem_ticket pt = requireAuthorizedProblem(idOrPtId, user);
		if ("Closed".equalsIgnoreCase(trim(pt.getPROBLEM_STATUS()))) {
			throw new MobileApiException(HttpStatus.CONFLICT, "problem_closed", "Closed problems cannot be assigned");
		}

		String assignType = nonEmptyOr(req.getAssignType(), "Engineer");
		boolean toGroup = "Group".equalsIgnoreCase(assignType);
		String targetEng = trim(req.getAssignedTo());
		String targetGroup = trim(req.getGroup());
		if (!toGroup && targetEng.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"assignedTo is required when assignType is Engineer");
		}
		if (toGroup && targetGroup.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"group is required when assignType is Group");
		}

		loginmaster eng = null;
		if (!toGroup) {
			eng = findCompanyUser(targetEng, user.getCompany());
			if (eng == null) {
				throw new MobileApiException(HttpStatus.NOT_FOUND, "assignee_not_found",
						"Target engineer was not found in your company");
			}
		}

		String ptId = resolvedPtId(pt);
		LocalDateTime now = LocalDateTime.now();
		String dateStr = now.format(DATE_FORMAT);
		String timeStr = now.format(TIME_FORMAT);
		String activityStr = now.format(ACTIVITY_FORMAT);
		String newStatus = "New".equalsIgnoreCase(trim(pt.getPROBLEM_STATUS())) ? "Assigned" : "Re-Assigned";

		if (!trim(req.getPriority()).isEmpty()) pt.setPRIORITY(trim(req.getPriority()));
		if (!trim(req.getSeverity()).isEmpty()) pt.setSEVERITY(trim(req.getSeverity()));
		pt.setPROBLEM_STATUS(newStatus);
		pt.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().update(pt);

		problem_ticket_assigned pa = currentSession().get(problem_ticket_assigned.class, ptId);
		boolean isNew = pa == null;
		if (isNew) {
			pa = new problem_ticket_assigned();
			pa.setPT_ID(ptId);
		}
		pa.setPT_RAISE_DATE(nonEmptyOr(pt.getPT_DATE(), dateStr));
		pa.setPT_USER_NAME(nonEmptyOr(pt.getPT_REQUESTER(), "NA"));
		pa.setPT_USER_COMPANY(nonEmptyOr(pt.getPT_COMPANY(), "NA"));
		pa.setPT_USER_BRANCH(nonEmptyOr(pt.getPT_BRANCH(), "NA"));
		pa.setPT_USER_DEPARTMENT(nonEmptyOr(pt.getPT_DEPARTMENT(), "NA"));
		pa.setT_PROBLEM_CATEGORY(nonEmptyOr(pt.getT_PROBLEM_CATEGORY(), "NA"));
		pa.setT_PROBLEM_SUBCAT1(nonEmptyOr(pt.getT_PROBLEM_SUBCAT1(), "NA"));
		pa.setT_PROBLEM_SUBCAT2(nonEmptyOr(pt.getT_PROBLEM_SUBCAT2(), "NA"));
		pa.setPT_SUBJECT(nonEmptyOr(pt.getPT_SUBJECT(), "NA"));
		pa.setPT_DESC(nonEmptyOr(pt.getPT_DESC(), ""));
		pa.setPRIORITY(nonEmptyOr(pt.getPRIORITY(), "Medium"));
		pa.setSEVERITY(nonEmptyOr(pt.getSEVERITY(), "Medium"));
		pa.setPROBLEM_STATUS(newStatus);
		pa.setPT_ASSIGN_DATE(dateStr);
		pa.setPT_ASSIGN_TIME(timeStr);
		pa.setCURRENT_ACTIVITY_TIME(activityStr);
		pa.setTP_NAME(user.getUsername());
		pa.setTP_FULLNAME(nonEmptyOr(user.getFullname(), user.getUsername()));
		pa.setPT_TP_COMAPNY(nonEmptyOr(user.getCompany(), "NA"));
		pa.setPT_ASSIGN_TO(toGroup ? "Group" : "Engineer");

		if (toGroup) {
			pa.setENGINEER_NAME("NA");
			pa.setENGINEER_FULLNAME("NA");
			pa.setENGINEER_GROUP(targetGroup);
			pa.setPT_ENGINEER_COMPANY(nonEmptyOr(user.getCompany(), "NA"));
		} else {
			pa.setENGINEER_NAME(trim(eng.getUSERNAME()));
			pa.setENGINEER_FULLNAME(nonEmptyOr(eng.getFULL_NAME(), eng.getUSERNAME()));
			pa.setENGINEER_GROUP(nonEmptyOr(targetGroup, nonEmptyOr(eng.getGROUP_NAME(), "NA")));
			pa.setPT_ENGINEER_COMPANY(nonEmptyOr(eng.getCOMPANY(), nonEmptyOr(user.getCompany(), "NA")));
		}
		currentSession().saveOrUpdate(pa);

		ensureProblemSlaStarted(pt, activityStr);
		String targetLabel = toGroup ? "Group " + targetGroup : pa.getENGINEER_FULLNAME();
		saveTracking(pt, newStatus, newStatus + " to " + targetLabel, activityStr, user);
		return getProblemDetail(ptId, user);
	}

	public Map<String, Object> recordRca(String idOrPtId, Map<String, Object> body, MobileUserClaims user) {
		requireStaffRole(user);
		String causeNotes = reqField(body, "causeNotes");
		String workaround = optField(body, "workaround", "");
		problem_ticket pt = requireAuthorizedProblem(idOrPtId, user);
		String ptId = resolvedPtId(pt);
		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);

		pt.setPROBLEM_STATUS("RCA Done");
		pt.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().update(pt);

		problem_ticket_resolved pr = getOrInitResolution(pt, user);
		pr.setPROBLEM_STATUS("RCA Done");
		pr.setPT_RCA_DATE(activityStr);
		pr.setCAUSE_NOTES(causeNotes);
		if (!workaround.isEmpty()) pr.setWORKAROUND(workaround);
		pr.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().saveOrUpdate(pr);

		problem_sla sla = currentSession().get(problem_sla.class, ptId);
		if (sla != null) {
			sla.setPROBLEM_STATUS("RCA Done");
			sla.setRCA_END_TIME(activityStr);
			sla.setRCA_SLA_STATUS("Achieved");
			if (trim(sla.getFIX_START_TIME()).isEmpty()) sla.setFIX_START_TIME(activityStr);
			sla.setFIX_SLA_STATUS("In Progress");
			currentSession().update(sla);
		}
		saveTracking(pt, "RCA Done", "RCA recorded: " + causeNotes, activityStr, user);
		return getProblemDetail(ptId, user);
	}

	public Map<String, Object> recordFixInProcess(String idOrPtId, Map<String, Object> body, MobileUserClaims user) {
		requireStaffRole(user);
		String fixNotes = reqField(body, "fixNotes");
		problem_ticket pt = requireAuthorizedProblem(idOrPtId, user);
		String ptId = resolvedPtId(pt);
		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);

		pt.setPROBLEM_STATUS("Fix In Process");
		pt.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().update(pt);

		problem_ticket_resolved pr = getOrInitResolution(pt, user);
		pr.setPROBLEM_STATUS("Fix In Process");
		pr.setPT_FIXINPROCESS_DATE(activityStr);
		pr.setFIX_NOTES(fixNotes);
		pr.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().saveOrUpdate(pr);

		problem_sla sla = currentSession().get(problem_sla.class, ptId);
		if (sla != null) {
			sla.setPROBLEM_STATUS("Fix In Process");
			if (trim(sla.getFIX_START_TIME()).isEmpty()) sla.setFIX_START_TIME(activityStr);
			sla.setFIX_SLA_STATUS("In Progress");
			currentSession().update(sla);
		}
		saveTracking(pt, "Fix In Process", "Fix in process: " + fixNotes, activityStr, user);
		return getProblemDetail(ptId, user);
	}

	public Map<String, Object> resolveProblem(String idOrPtId, Map<String, Object> body, MobileUserClaims user) {
		requireStaffRole(user);
		String resolveNotes = reqField(body, "resolveNotes");
		String resolutionCode = optField(body, "resolutionCode", "Resolved");
		problem_ticket pt = requireAuthorizedProblem(idOrPtId, user);
		String ptId = resolvedPtId(pt);
		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);

		pt.setPROBLEM_STATUS("Resolved");
		pt.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().update(pt);

		problem_ticket_resolved pr = getOrInitResolution(pt, user);
		pr.setPROBLEM_STATUS("Resolved");
		pr.setPT_RESOLVE_DATE(activityStr);
		pr.setRESOLVE_NOTES(resolveNotes);
		pr.setRESOLUTION_CODE(resolutionCode);
		pr.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().saveOrUpdate(pr);

		problem_sla sla = currentSession().get(problem_sla.class, ptId);
		if (sla != null) {
			sla.setPROBLEM_STATUS("Resolved");
			sla.setFIX_END_TIME(activityStr);
			sla.setFIX_SLA_STATUS("Achieved");
			sla.setTOTAL_END_TIME(activityStr);
			sla.setTOTAL_SLA_STATUS("Achieved");
			currentSession().update(sla);
		}
		saveTracking(pt, "Resolved", "Problem resolved: " + resolveNotes, activityStr, user);
		return getProblemDetail(ptId, user);
	}

	public Map<String, Object> closeProblem(
			String idOrPtId, MobileCloseTicketRequest req, MobileUserClaims user) {
		requireStaffRole(user);
		problem_ticket pt = requireAuthorizedProblem(idOrPtId, user);
		String ptId = resolvedPtId(pt);
		String reason = (req == null || trim(req.getReason()).isEmpty())
				? "Closed via mobile"
				: trim(req.getReason());
		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);

		pt.setPROBLEM_STATUS("Closed");
		pt.setPT_CLOSEBY(user.getUsername());
		pt.setPT_CLOSEBY_FULLNAME(nonEmptyOr(user.getFullname(), user.getUsername()));
		pt.setPT_CLOSE_BY_COMAPNY(nonEmptyOr(user.getCompany(), "NA"));
		pt.setPT_CLOSEDATE(activityStr);
		pt.setP_CLOSED_NOTES(reason);
		pt.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().update(pt);

		problem_ticket_assigned pa = currentSession().get(problem_ticket_assigned.class, ptId);
		if (pa != null) {
			pa.setPROBLEM_STATUS("Closed");
			pa.setPT_CLOSEBY(user.getUsername());
			pa.setPT_CLOSEDATE(activityStr);
			pa.setPT_CLOSE_BY_COMPANY(nonEmptyOr(user.getCompany(), "NA"));
			pa.setCURRENT_ACTIVITY_TIME(activityStr);
			currentSession().update(pa);
		}
		problem_sla sla = currentSession().get(problem_sla.class, ptId);
		if (sla != null) {
			sla.setPROBLEM_STATUS("Closed");
			if (trim(sla.getTOTAL_END_TIME()).isEmpty()) {
				sla.setTOTAL_END_TIME(activityStr);
				sla.setTOTAL_SLA_STATUS("Achieved");
			}
			currentSession().update(sla);
		}
		saveTracking(pt, "Closed", "Problem closed: " + reason, activityStr, user);
		return getProblemDetail(ptId, user);
	}

	public Map<String, Object> addComment(
			String idOrPtId, MobileTicketCommentRequest req, MobileUserClaims user) {
		requireStaffRole(user);
		if (req == null || trim(req.getMessage()).isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "message is required");
		}
		problem_ticket pt = requireAuthorizedProblem(idOrPtId, user);
		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);
		pt.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().update(pt);
		problem_ticket_tracking tr = saveTracking(pt, nonEmptyOr(pt.getPROBLEM_STATUS(), "New"),
				trim(req.getMessage()), activityStr, user);
		return toTrackingMap(tr);
	}

	// ---- Helpers ----

	private static void requireStaffRole(MobileUserClaims user) {
		String role = trim(user.getRole());
		if ("User".equalsIgnoreCase(role) || "Employee".equalsIgnoreCase(role)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only support staff or coordinators can access problem tickets");
		}
	}

	@SuppressWarnings("unchecked")
	private problem_ticket requireAuthorizedProblem(String idOrPtId, MobileUserClaims user) {
		String key = trim(idOrPtId);
		if (key.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Problem ticket ID is required");
		}
		problem_ticket found = null;
		if (key.chars().allMatch(Character::isDigit)) {
			found = currentSession().get(problem_ticket.class, Integer.parseInt(key));
		}
		if (found == null) {
			Query q = currentSession().createQuery("FROM problem_ticket WHERE PT_ID = :ptId");
			q.setParameter("ptId", key);
			q.setMaxResults(1);
			List<problem_ticket> rows = q.list();
			if (!rows.isEmpty()) found = rows.get(0);
		}
		if (found == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "problem_not_found", "Problem ticket not found");
		}
		String company = trim(user.getCompany());
		if (!company.isEmpty() && !company.equalsIgnoreCase(trim(found.getPT_COMPANY()))) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have access to this problem ticket");
		}
		return found;
	}

	@SuppressWarnings("unchecked")
	private loginmaster findCompanyUser(String key, String company) {
		StringBuilder hql = new StringBuilder("FROM loginmaster WHERE (LOWER(USERNAME) = :k OR LOWER(FULL_NAME) = :k) ");
		if (!trim(company).isEmpty()) hql.append("AND COMPANY = :company ");
		Query q = currentSession().createQuery(hql.toString());
		q.setParameter("k", trim(key).toLowerCase(Locale.ROOT));
		if (!trim(company).isEmpty()) q.setParameter("company", trim(company));
		q.setMaxResults(1);
		List<loginmaster> rows = q.list();
		return rows.isEmpty() ? null : rows.get(0);
	}

	private problem_ticket_resolved getOrInitResolution(problem_ticket pt, MobileUserClaims user) {
		String ptId = resolvedPtId(pt);
		problem_ticket_resolved pr = currentSession().get(problem_ticket_resolved.class, ptId);
		if (pr == null) {
			pr = new problem_ticket_resolved();
			pr.setPT_ID(ptId);
			pr.setPT_USER_NAME(nonEmptyOr(pt.getPT_REQUESTER(), "NA"));
			pr.setPT_USER_COMPANY(nonEmptyOr(pt.getPT_COMPANY(), "NA"));
			pr.setPT_USER_BRANCH(nonEmptyOr(pt.getPT_BRANCH(), "NA"));
			pr.setPT_USER_DEPARTMENT(nonEmptyOr(pt.getPT_DEPARTMENT(), "NA"));
			pr.setT_PROBLEM_CATEGORY(nonEmptyOr(pt.getT_PROBLEM_CATEGORY(), "NA"));
			pr.setT_PROBLEM_SUBCAT1(nonEmptyOr(pt.getT_PROBLEM_SUBCAT1(), "NA"));
			pr.setT_PROBLEM_SUBCAT2(nonEmptyOr(pt.getT_PROBLEM_SUBCAT2(), "NA"));
			pr.setPT_SUBJECT(nonEmptyOr(pt.getPT_SUBJECT(), "NA"));
			pr.setPT_DESC(nonEmptyOr(pt.getPT_DESC(), ""));
			pr.setPT_PRIORITY(nonEmptyOr(pt.getPRIORITY(), "Medium"));
			pr.setSEVERITY(nonEmptyOr(pt.getSEVERITY(), "Medium"));
		}
		pr.setENGINEER_NAME(user.getUsername());
		pr.setENGINEER_FULLNAME(nonEmptyOr(user.getFullname(), user.getUsername()));
		pr.setPT_RESOLVED_ENGINEER_COMPANY(nonEmptyOr(user.getCompany(), "NA"));
		return pr;
	}

	private void ensureProblemSlaStarted(problem_ticket pt, String nowStr) {
		String ptId = resolvedPtId(pt);
		problem_sla sla = currentSession().get(problem_sla.class, ptId);
		if (sla == null) {
			sla = new problem_sla();
			sla.setPT_ID(ptId);
			sla.setPRIORITY(nonEmptyOr(pt.getPRIORITY(), "Medium"));
			sla.setSEVERITY(nonEmptyOr(pt.getSEVERITY(), "Medium"));
			sla.setPROBLEM_STATUS(nonEmptyOr(pt.getPROBLEM_STATUS(), "Assigned"));
			sla.setRCA_START_TIME(nowStr);
			sla.setRCA_SLA_STATUS("In Progress");
			sla.setTOTAL_START_TIME(nowStr);
			sla.setTOTAL_SLA_STATUS("In Progress");
			currentSession().save(sla);
		} else {
			sla.setPROBLEM_STATUS(nonEmptyOr(pt.getPROBLEM_STATUS(), sla.getPROBLEM_STATUS()));
			currentSession().update(sla);
		}
	}

	private problem_ticket_tracking saveTracking(
			problem_ticket pt, String status, String message, String activityDateTime, MobileUserClaims user) {
		problem_ticket_tracking tr = new problem_ticket_tracking();
		tr.setSR_NO(nextId(currentSession(), "problem_ticket_tracking", "SR_NO"));
		tr.setPT_ID(resolvedPtId(pt));
		tr.setACTIVITY_DATE(activityDateTime);
		tr.setACTIVITY_DATE_TIME(activityDateTime);
		tr.setACTIVITY_NAME(user.getUsername());
		tr.setACTIVITY_NAME_COMPANY(nonEmptyOr(user.getCompany(), "NA"));
		tr.setT_PROBLEM_CATEGORY(nonEmptyOr(pt.getT_PROBLEM_CATEGORY(), "NA"));
		tr.setT_PROBLEM_SUBCAT1(nonEmptyOr(pt.getT_PROBLEM_SUBCAT1(), "NA"));
		tr.setT_PROBLEM_SUBCAT2(nonEmptyOr(pt.getT_PROBLEM_SUBCAT2(), "NA"));
		tr.setPT_SUBJECT(nonEmptyOr(pt.getPT_SUBJECT(), "NA"));
		tr.setPROBLEM_STATUS(status);
		tr.setPRIORITY(nonEmptyOr(pt.getPRIORITY(), "Medium"));
		tr.setSEVERITY(nonEmptyOr(pt.getSEVERITY(), "Medium"));
		tr.setP_MESSAGE(message);
		tr.setPROBLEM_TICKET_RAISED_NAME(nonEmptyOr(pt.getPT_REQUESTER(), user.getUsername()));
		currentSession().save(tr);
		return tr;
	}

	private Map<String, Object> findAssignmentMap(String ptId) {
		problem_ticket_assigned pa = currentSession().get(problem_ticket_assigned.class, ptId);
		if (pa == null) return null;
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("problemId", pa.getPT_ID());
		map.put("assignToType", nonEmptyOr(pa.getPT_ASSIGN_TO(), "Engineer"));
		map.put("engineerUsername", nonEmptyOr(pa.getENGINEER_NAME(), "NA"));
		map.put("engineerName", nonEmptyOr(pa.getENGINEER_FULLNAME(), "NA"));
		map.put("engineerGroup", nonEmptyOr(pa.getENGINEER_GROUP(), "NA"));
		map.put("assignedBy", nonEmptyOr(pa.getTP_FULLNAME(), nonEmptyOr(pa.getTP_NAME(), "NA")));
		map.put("assignDate", nonEmptyOr(pa.getPT_ASSIGN_DATE(), ""));
		map.put("status", nonEmptyOr(pa.getPROBLEM_STATUS(), "NA"));
		return map;
	}

	private Map<String, Object> findResolutionMap(String ptId) {
		problem_ticket_resolved pr = currentSession().get(problem_ticket_resolved.class, ptId);
		if (pr == null) return null;
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("problemId", pr.getPT_ID());
		map.put("status", nonEmptyOr(pr.getPROBLEM_STATUS(), "NA"));
		map.put("causeNotes", nonEmptyOr(pr.getCAUSE_NOTES(), ""));
		map.put("workaround", nonEmptyOr(pr.getWORKAROUND(), ""));
		map.put("fixNotes", nonEmptyOr(pr.getFIX_NOTES(), ""));
		map.put("resolveNotes", nonEmptyOr(pr.getRESOLVE_NOTES(), ""));
		map.put("resolutionCode", nonEmptyOr(pr.getRESOLUTION_CODE(), ""));
		map.put("rcaDate", nonEmptyOr(pr.getPT_RCA_DATE(), ""));
		map.put("fixDate", nonEmptyOr(pr.getPT_FIXINPROCESS_DATE(), ""));
		map.put("resolveDate", nonEmptyOr(pr.getPT_RESOLVE_DATE(), ""));
		return map;
	}

	private static String resolvedPtId(problem_ticket pt) {
		String id = trim(pt.getPT_ID());
		return id.isEmpty() ? "PRB-" + pt.getPT_SRNO() : id;
	}

	private static List<Map<String, Object>> toProblemMaps(List<problem_ticket> rows) {
		List<Map<String, Object>> list = new ArrayList<>(rows.size());
		for (problem_ticket pt : rows) {
			list.add(toProblemMap(pt));
		}
		return list;
	}

	private static Map<String, Object> toProblemMap(problem_ticket pt) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", pt.getPT_SRNO());
		map.put("problemId", resolvedPtId(pt));
		map.put("subject", nonEmptyOr(pt.getPT_SUBJECT(), "NA"));
		map.put("description", nonEmptyOr(pt.getPT_DESC(), ""));
		map.put("status", nonEmptyOr(pt.getPROBLEM_STATUS(), "New"));
		map.put("priority", nonEmptyOr(pt.getPRIORITY(), "Medium"));
		map.put("severity", nonEmptyOr(pt.getSEVERITY(), "Medium"));
		map.put("category", nonEmptyOr(pt.getT_PROBLEM_CATEGORY(), "General"));
		map.put("subCategory1", nonEmptyOr(pt.getT_PROBLEM_SUBCAT1(), "NA"));
		map.put("subCategory2", nonEmptyOr(pt.getT_PROBLEM_SUBCAT2(), "NA"));
		map.put("attachedIncidents", nonEmptyOr(pt.getATTACHED_INCIDENTS(), ""));
		map.put("requester", nonEmptyOr(pt.getPT_REQUESTER(), ""));
		map.put("requesterName", nonEmptyOr(pt.getPT_REQUESTER_FULLNAME(), ""));
		map.put("company", nonEmptyOr(pt.getPT_COMPANY(), ""));
		map.put("branch", nonEmptyOr(pt.getPT_BRANCH(), "NA"));
		map.put("department", nonEmptyOr(pt.getPT_DEPARTMENT(), "NA"));
		map.put("date", nonEmptyOr(pt.getPT_DATE(), ""));
		map.put("lastActivityTime", nonEmptyOr(pt.getCURRENT_ACTIVITY_TIME(), ""));
		return map;
	}

	private static Map<String, Object> toTrackingMap(problem_ticket_tracking tr) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", tr.getSR_NO());
		map.put("problemId", nonEmptyOr(tr.getPT_ID(), "NA"));
		map.put("status", nonEmptyOr(tr.getPROBLEM_STATUS(), "NA"));
		map.put("message", nonEmptyOr(tr.getP_MESSAGE(), ""));
		map.put("actor", nonEmptyOr(tr.getACTIVITY_NAME(), "NA"));
		map.put("activityDate", nonEmptyOr(tr.getACTIVITY_DATE(), ""));
		return map;
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}
}
