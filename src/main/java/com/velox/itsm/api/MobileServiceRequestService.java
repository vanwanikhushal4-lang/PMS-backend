package com.velox.itsm.api;

import static com.velox.itsm.api.MobileAdminSupport.hasField;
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
import com.velox.itsm.model.service_request;
import com.velox.itsm.model.service_request_sla;
import com.velox.itsm.model.service_request_sla_master;
import com.velox.itsm.model.service_request_tracking;
import com.velox.itsm.model.servicecataloguemaster;

/**
 * Manages Helpdesk Service Requests, multi-level approvals, engineer assignment, SLA, and lifecycle transitions.
 */
@Service
@Transactional
public class MobileServiceRequestService {

	private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
	private static final DateTimeFormatter ACTIVITY_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss");

	private final SessionFactory sessionFactory;

	public MobileServiceRequestService(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listServiceRequests(
			String statusFilter, Boolean mineOnly, Boolean pendingApproval, Boolean assignedToMe,
			MobileUserClaims user) {
		String company = trim(user.getCompany());
		String username = trim(user.getUsername());
		String status = trim(statusFilter);
		boolean isEndUser = "User".equalsIgnoreCase(trim(user.getRole())) || "Employee".equalsIgnoreCase(trim(user.getRole()));

		StringBuilder hql = new StringBuilder("FROM service_request WHERE 1=1 ");
		if (!company.isEmpty()) {
			hql.append("AND T_COMPANY = :company ");
		}
		if (Boolean.TRUE.equals(mineOnly) || (isEndUser && !Boolean.TRUE.equals(pendingApproval))) {
			hql.append("AND T_REQUESTER = :username ");
		}
		if (Boolean.TRUE.equals(assignedToMe)) {
			hql.append("AND LOWER(ASSIGN_ENGG_NAME) = :lowerUser ");
		}
		if (Boolean.TRUE.equals(pendingApproval)) {
			hql.append("AND ((LOWER(LEVEL_1_STATUS) = 'pending' AND LOWER(LEVEL_1_APPROVER_NAME) = :lowerUser) "
					+ "OR (LOWER(LEVEL_1_STATUS) = 'approved' AND LOWER(LEVEL_2_STATUS) = 'pending' "
					+ "AND LOWER(LEVEL_2_APPROVER_NAME) = :lowerUser)) ");
		}
		if (!status.isEmpty()) {
			hql.append("AND LOWER(STATUS) = :status ");
		}
		hql.append("ORDER BY T_SRNO DESC");

		Query q = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) q.setParameter("company", company);
		if (hql.indexOf(":username") >= 0) q.setParameter("username", username);
		if (hql.indexOf(":lowerUser") >= 0) q.setParameter("lowerUser", username.toLowerCase(Locale.ROOT));
		if (!status.isEmpty()) q.setParameter("status", status.toLowerCase(Locale.ROOT));
		q.setMaxResults(100);

		List<service_request> rows = q.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (service_request sr : rows) {
			items.add(toServiceRequestMap(sr));
		}
		return items;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getServiceRequestDetail(String idOrTid, MobileUserClaims user) {
		service_request sr = requireAuthorizedSr(idOrTid, user);
		String tid = resolvedSrId(sr);
		Query tq = currentSession().createQuery(
				"FROM service_request_tracking WHERE T_ID = :tid ORDER BY SR_NO DESC");
		tq.setParameter("tid", tid);
		tq.setMaxResults(50);
		List<service_request_tracking> rows = tq.list();
		List<Map<String, Object>> tracking = new ArrayList<>(rows.size());
		for (service_request_tracking tr : rows) {
			tracking.add(toTrackingMap(tr));
		}
		Map<String, Object> detail = toServiceRequestMap(sr);
		detail.put("tracking", tracking);
		return detail;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getServiceRequestSla(String idOrTid, MobileUserClaims user) {
		service_request sr = requireAuthorizedSr(idOrTid, user);
		String tid = resolvedSrId(sr);
		service_request_sla sla = currentSession().get(service_request_sla.class, tid);
		service_request_sla_master policy = findSrSlaMaster(sr.getT_COMPANY(), sr.getPRIORITY(), sr.getSEVERITY());

		Map<String, Object> slaMap = null;
		if (sla != null) {
			slaMap = new LinkedHashMap<>();
			slaMap.put("ticketId", nonEmptyOr(sla.getTICKET_ID(), tid));
			slaMap.put("status", nonEmptyOr(sla.getSERVICE_REQUEST_SLA_STATUS(), "NA"));
			slaMap.put("slaTime", nonEmptyOr(sla.getSERVICE_REQUEST_SLA_TIME(), ""));
			slaMap.put("slaTarget", nonEmptyOr(sla.getSERVICE_REQUEST_SLA_TARGET(), ""));
			slaMap.put("startDate", nonEmptyOr(sla.getSTART_DATE(), ""));
			slaMap.put("stopDate", nonEmptyOr(sla.getSTOP_DATE(), ""));
			slaMap.put("elapsedTime", nonEmptyOr(sla.getELAPSED_TIME(), ""));
		}
		Map<String, Object> policyMap = null;
		if (policy != null) {
			policyMap = new LinkedHashMap<>();
			policyMap.put("priority", nonEmptyOr(policy.getPRIORITY_NAME(), ""));
			policyMap.put("severity", nonEmptyOr(policy.getSEVERITY_NAME(), ""));
			policyMap.put("days", policy.getDAYS());
			policyMap.put("hours", policy.getHOURS());
			policyMap.put("minutes", policy.getMINUTES());
			policyMap.put("targetTime", nonEmptyOr(policy.getSERVICE_REQUEST_TARGET_TIME(), ""));
		}

		Map<String, Object> res = new LinkedHashMap<>();
		res.put("serviceRequest", toServiceRequestMap(sr));
		res.put("sla", slaMap);
		res.put("slaPolicy", policyMap);
		return res;
	}

	public Map<String, Object> createServiceRequest(Map<String, Object> body, MobileUserClaims actor) {
		if (body == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"Service request payload is required");
		}
		String requesterUsername = optField(body, "requesterUsername", "");
		loginmaster targetRequester = null;
		if (!requesterUsername.isEmpty() && !requesterUsername.equalsIgnoreCase(actor.getUsername())) {
			requireStaffRole(actor, "Only support staff can raise service requests on behalf of others");
			targetRequester = findCompanyUser(requesterUsername, actor.getCompany());
			if (targetRequester == null) {
				throw new MobileApiException(HttpStatus.NOT_FOUND, "requester_not_found",
						"Requester was not found in your company");
			}
		}

		servicecataloguemaster catalogue = null;
		if (hasField(body, "catalogueId") && body.get("catalogueId") != null) {
			int catId = MobileAdminSupport.optInt(body, "catalogueId", 0);
			if (catId > 0) {
				catalogue = currentSession().get(servicecataloguemaster.class, catId);
			}
		}

		String subject = hasField(body, "subject")
				? reqField(body, "subject")
				: (catalogue != null ? nonEmptyOr(catalogue.getSUBJECT(), "") : "");
		String description = reqField(body, "description");
		if (subject.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "subject is required");
		}

		int nextSrNo = nextId(currentSession(), "service_request", "T_SRNO");
		String tid = "SR-" + nextSrNo;
		LocalDateTime now = LocalDateTime.now();
		String dateStr = now.format(DATE_FORMAT);
		String activityStr = now.format(ACTIVITY_FORMAT);

		String company = targetRequester != null
				? nonEmptyOr(targetRequester.getCOMPANY(), nonEmptyOr(actor.getCompany(), "NA"))
				: nonEmptyOr(actor.getCompany(), "NA");

		service_request sr = new service_request();
		sr.setT_SRNO(nextSrNo);
		sr.setT_ID(tid);
		sr.setT_DATE(dateStr);
		sr.setCURRENT_STATUS_ACTIVITY_TIME(activityStr);
		sr.setT_REQUESTER(targetRequester != null ? trim(targetRequester.getUSERNAME()) : actor.getUsername());
		sr.setT_REQUESTER_FULLNAME(targetRequester != null
				? nonEmptyOr(targetRequester.getFULL_NAME(), targetRequester.getUSERNAME())
				: nonEmptyOr(actor.getFullname(), actor.getUsername()));
		sr.setT_MAIL(targetRequester != null ? nonEmptyOr(targetRequester.getEMAIL(), "") : "");
		sr.setT_PHONE(targetRequester != null ? nonEmptyOr(targetRequester.getPHONE(), "") : "");
		sr.setT_COMPANY(company);
		sr.setT_BRANCH(optField(body, "branch",
				targetRequester != null ? nonEmptyOr(targetRequester.getBRANCH(), "NA") : nonEmptyOr(actor.getBranch(), "NA")));
		sr.setT_DEPARTMENT(optField(body, "department",
				targetRequester != null ? nonEmptyOr(targetRequester.getDEPARTMENT(), "NA") : nonEmptyOr(actor.getDepartment(), "NA")));
		sr.setT_CATEGORY(optField(body, "category", catalogue != null ? nonEmptyOr(catalogue.getCAT_NAME(), "General") : "General"));
		sr.setT_SUBCAT1(optField(body, "subCategory1", catalogue != null ? nonEmptyOr(catalogue.getSUB_CATEGORY1(), "NA") : "NA"));
		sr.setT_SUBCAT2(optField(body, "subCategory2", catalogue != null ? nonEmptyOr(catalogue.getSUB_CATEGORY2(), "NA") : "NA"));
		sr.setT_SUBJECT(subject);
		sr.setT_DESC(description);
		sr.setPRIORITY(optField(body, "priority", catalogue != null ? nonEmptyOr(catalogue.getPRIORITY(), "Medium") : "Medium"));
		sr.setSEVERITY(optField(body, "severity", catalogue != null ? nonEmptyOr(catalogue.getSEVERITY(), "Medium") : "Medium"));
		sr.setREQUEST_TYPE(optField(body, "requestType", catalogue != null ? nonEmptyOr(catalogue.getSERVICE_REQUEST_TYPE(), "Standard") : "Standard"));
		sr.setREQUEST_COST(optField(body, "requestCost", catalogue != null ? nonEmptyOr(catalogue.getREQUEST_COST(), "0") : "0"));
		sr.setASSIGNED_GROUP(optField(body, "assignedGroup", catalogue != null ? nonEmptyOr(catalogue.getGROUP_NAME(), "NA") : "NA"));
		sr.setREQUEST_MODE(targetRequester != null ? "Mobile-OnBehalf" : "Mobile");
		sr.setRAISED_BY_USERNAME(actor.getUsername());
		sr.setRAISED_BY_FULLNAME(nonEmptyOr(actor.getFullname(), actor.getUsername()));
		sr.setRAISED_BY_COMPANY(nonEmptyOr(actor.getCompany(), "NA"));

		String approvalLevel = optField(body, "approvalLevel",
				catalogue != null ? nonEmptyOr(catalogue.getAPPROVAL_LEVEL(), "0") : "0");
		sr.setAPPROVAL_LEVEL(approvalLevel);
		String l1Desig = optField(body, "level1Designation",
				catalogue != null ? nonEmptyOr(catalogue.getLEVEL_ONE_DESIGNATION(), "NA") : "NA");
		String l2Desig = optField(body, "level2Designation",
				catalogue != null ? nonEmptyOr(catalogue.getLEVEL_TWO_DESIGNATION(), "NA") : "NA");
		sr.setLEVEL_1_DESIGNATION(l1Desig);
		sr.setLEVEL_2_DESIGNATION(l2Desig);

		boolean needsApproval = "1".equals(approvalLevel) || "2".equals(approvalLevel);
		if (needsApproval) {
			String l1Approver = optField(body, "level1Approver", findApproverByDesignation(company, l1Desig));
			sr.setLEVEL_1_APPROVER_NAME(l1Approver);
			sr.setLEVEL_1_STATUS("Pending");
			if ("2".equals(approvalLevel)) {
				String l2Approver = optField(body, "level2Approver", findApproverByDesignation(company, l2Desig));
				sr.setLEVEL_2_APPROVER_NAME(l2Approver);
				sr.setLEVEL_2_STATUS("Pending");
			}
			sr.setSTATUS("Pending For Approval");
		} else {
			sr.setSTATUS("New");
		}

		currentSession().save(sr);
		saveTracking(sr, sr.getSTATUS(), "Service request raised from mobile", activityStr, actor);
		return toServiceRequestMap(sr);
	}

	public Map<String, Object> decideApproval(String idOrTid, Map<String, Object> body, MobileUserClaims actor) {
		service_request sr = requireAuthorizedSr(idOrTid, actor);
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		if (!"approve".equals(decision) && !"reject".equals(decision)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		String notes = optField(body, "notes", "");
		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);
		boolean isAdmin = MobileRoleGuard.hasRole(actor, "Admin");

		boolean l1Pending = "Pending".equalsIgnoreCase(trim(sr.getLEVEL_1_STATUS()));
		boolean l2Pending = "Approved".equalsIgnoreCase(trim(sr.getLEVEL_1_STATUS()))
				&& "Pending".equalsIgnoreCase(trim(sr.getLEVEL_2_STATUS()));
		if (!l1Pending && !l2Pending) {
			throw new MobileApiException(HttpStatus.CONFLICT, "invalid_state",
					"Service request does not have a pending approval step");
		}

		String expectedApprover = l1Pending ? trim(sr.getLEVEL_1_APPROVER_NAME()) : trim(sr.getLEVEL_2_APPROVER_NAME());
		if (!isAdmin && !expectedApprover.isEmpty() && !"NA".equalsIgnoreCase(expectedApprover)
				&& !expectedApprover.equalsIgnoreCase(actor.getUsername())) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You are not the assigned approver for this step");
		}

		if (l1Pending) {
			sr.setLEVEL_1_APPROVER_NAME(actor.getUsername());
			sr.setLEVEL_1_APPROVER_FULLNAME(nonEmptyOr(actor.getFullname(), actor.getUsername()));
			sr.setLEVEL_1_NOTES(notes);
			sr.setLEVEL_1_TIMESTAMP(activityStr);
			if ("approve".equals(decision)) {
				sr.setLEVEL_1_STATUS("Approved");
				sr.setSTATUS("2".equals(trim(sr.getAPPROVAL_LEVEL())) ? "Pending For L2 Approval" : "Approved");
			} else {
				sr.setLEVEL_1_STATUS("Rejected");
				sr.setSTATUS("Rejected");
			}
		} else {
			sr.setLEVEL_2_APPROVER_NAME(actor.getUsername());
			sr.setLEVEL_2_APPROVER_FULLNAME(nonEmptyOr(actor.getFullname(), actor.getUsername()));
			sr.setLEVEL_2_NOTES(notes);
			sr.setLEVEL_2_TIMESTAMP(activityStr);
			if ("approve".equals(decision)) {
				sr.setLEVEL_2_STATUS("Approved");
				sr.setSTATUS("Approved");
			} else {
				sr.setLEVEL_2_STATUS("Rejected");
				sr.setSTATUS("Rejected");
			}
		}
		sr.setCURRENT_STATUS_ACTIVITY_TIME(activityStr);
		currentSession().update(sr);

		saveTracking(sr, sr.getSTATUS(),
				"Approval decision (" + decision + ")" + (notes.isEmpty() ? "" : ": " + notes),
				activityStr, actor);
		return getServiceRequestDetail(resolvedSrId(sr), actor);
	}

	public Map<String, Object> assignServiceRequest(
			String idOrTid, MobileAssignTicketRequest req, MobileUserClaims actor) {
		requireStaffRole(actor, "Only support staff or coordinators can assign service requests");
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Assignment payload is required");
		}
		service_request sr = requireAuthorizedSr(idOrTid, actor);
		if ("Closed".equalsIgnoreCase(trim(sr.getSTATUS())) || "Rejected".equalsIgnoreCase(trim(sr.getSTATUS()))) {
			throw new MobileApiException(HttpStatus.CONFLICT, "invalid_state",
					"Closed or Rejected service requests cannot be assigned");
		}

		String assignType = nonEmptyOr(req.getAssignType(), "Engineer");
		boolean toGroup = "Group".equalsIgnoreCase(assignType);
		String targetEngineer = trim(req.getAssignedTo());
		String targetGroup = trim(req.getGroup());
		if (!toGroup && targetEngineer.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"assignedTo is required when assignType is Engineer");
		}
		if (toGroup && targetGroup.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"group is required when assignType is Group");
		}

		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);
		String newStatus = "New".equalsIgnoreCase(trim(sr.getSTATUS())) || "Approved".equalsIgnoreCase(trim(sr.getSTATUS()))
				? "Assigned" : "Re-Assigned";
		if (!trim(req.getPriority()).isEmpty()) sr.setPRIORITY(trim(req.getPriority()));
		if (!trim(req.getSeverity()).isEmpty()) sr.setSEVERITY(trim(req.getSeverity()));
		sr.setSTATUS(newStatus);
		sr.setASSIGN_TO(toGroup ? "Group" : "Engineer");
		sr.setREQUEST_ASSIGN_DATE(activityStr);
		sr.setCURRENT_STATUS_ACTIVITY_TIME(activityStr);
		sr.setASSIGN_ENGG_NOTE(nonEmptyOr(req.getNote(), "Assigned via mobile"));
		sr.setTP_ASSIGN_BY_NAME(actor.getUsername());
		sr.setTP_ASSIGN_BY_FULLNAME(nonEmptyOr(actor.getFullname(), actor.getUsername()));
		sr.setTP_ASSIGN_COMPANY(nonEmptyOr(actor.getCompany(), "NA"));

		String targetLabel;
		if (toGroup) {
			sr.setASSIGN_ENGG_NAME("NA");
			sr.setASSIGN_ENGG_FULLNAME("NA");
			sr.setASSIGN_ENGG_GROUP(targetGroup);
			sr.setASSIGNED_GROUP(targetGroup);
			targetLabel = "Group " + targetGroup;
		} else {
			loginmaster eng = findCompanyUser(targetEngineer, actor.getCompany());
			if (eng == null) {
				throw new MobileApiException(HttpStatus.NOT_FOUND, "assignee_not_found",
						"Target engineer was not found in your company");
			}
			sr.setASSIGN_ENGG_NAME(trim(eng.getUSERNAME()));
			sr.setASSIGN_ENGG_FULLNAME(nonEmptyOr(eng.getFULL_NAME(), eng.getUSERNAME()));
			sr.setASSIGN_ENGG_EMAIL(nonEmptyOr(eng.getEMAIL(), ""));
			sr.setASSIGN_ENGG_BRANCH(nonEmptyOr(eng.getBRANCH(), "NA"));
			sr.setASSIGN_ENGG_COMPANY(nonEmptyOr(eng.getCOMPANY(), nonEmptyOr(actor.getCompany(), "NA")));
			sr.setASSIGN_ENGG_GROUP(nonEmptyOr(targetGroup, nonEmptyOr(eng.getGROUP_NAME(), "NA")));
			targetLabel = sr.getASSIGN_ENGG_FULLNAME();
		}
		currentSession().update(sr);
		ensureSrSlaStarted(sr, activityStr);
		saveTracking(sr, newStatus, newStatus + " to " + targetLabel, activityStr, actor);
		return getServiceRequestDetail(resolvedSrId(sr), actor);
	}

	public Map<String, Object> resolveOrUpdateServiceRequest(
			String idOrTid, MobileResolveTicketRequest req, MobileUserClaims actor) {
		requireStaffRole(actor, "Only support staff or coordinators can update service request status");
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Resolution payload is required");
		}
		service_request sr = requireAuthorizedSr(idOrTid, actor);
		String rawStatus = trim(req.getStatus());
		String effectiveStatus;
		if (rawStatus.isEmpty() || "Resolved".equalsIgnoreCase(rawStatus)) {
			effectiveStatus = "Resolved";
		} else if ("Hold".equalsIgnoreCase(rawStatus)) {
			effectiveStatus = "Hold";
		} else if ("Work In Progress".equalsIgnoreCase(rawStatus) || "WIP".equalsIgnoreCase(rawStatus)) {
			effectiveStatus = "Work In Progress";
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_status",
					"status must be 'Work In Progress', 'Hold', or 'Resolved'");
		}
		String note = trim(req.getSolution());
		if (("Resolved".equals(effectiveStatus) || "Hold".equals(effectiveStatus)) && note.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"solution/note is required when marking Resolved or Hold");
		}

		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);
		sr.setSTATUS(effectiveStatus);
		sr.setCURRENT_STATUS_ACTIVITY_TIME(activityStr);
		if ("Resolved".equals(effectiveStatus)) {
			sr.setRESOLVE_DATE(activityStr);
			sr.setRESOLVE_BY_NAME(actor.getUsername());
			sr.setRESOLVE_BY_FULLNAME(nonEmptyOr(actor.getFullname(), actor.getUsername()));
			sr.setRESOLVE_BY_COMPANY(nonEmptyOr(actor.getCompany(), "NA"));
			sr.setRESOLVE_NOTE(note);
		}
		currentSession().update(sr);
		updateSrSlaStatus(resolvedSrId(sr), effectiveStatus, activityStr);
		saveTracking(sr, effectiveStatus, note.isEmpty() ? "Status updated to " + effectiveStatus : note, activityStr, actor);
		return getServiceRequestDetail(resolvedSrId(sr), actor);
	}

	public Map<String, Object> closeOrReopenServiceRequest(
			String idOrTid, boolean reopen, MobileCloseTicketRequest req, MobileUserClaims actor) {
		service_request sr = requireAuthorizedSr(idOrTid, actor);
		String reason = (req == null || trim(req.getReason()).isEmpty())
				? (reopen ? "Reopened via mobile" : "Closed via mobile")
				: trim(req.getReason());
		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);
		String newStatus = reopen ? "Re-Open" : "Closed";

		if (reopen) {
			String curr = trim(sr.getSTATUS());
			if (!"Resolved".equalsIgnoreCase(curr) && !"Closed".equalsIgnoreCase(curr)) {
				throw new MobileApiException(HttpStatus.CONFLICT, "invalid_state",
						"Only Resolved or Closed service requests can be reopened");
			}
			sr.setRE_OPEN_DATE_TIME(activityStr);
		} else {
			sr.setT_CLOSEBY(actor.getUsername());
			sr.setT_CLOSEBY_FULLNAME(nonEmptyOr(actor.getFullname(), actor.getUsername()));
			sr.setCLOSE_BY_COMPANY(nonEmptyOr(actor.getCompany(), "NA"));
			sr.setT_CLOSEDATE(activityStr);
			sr.setCLOSE_NOTES(reason);
		}
		sr.setSTATUS(newStatus);
		sr.setCURRENT_STATUS_ACTIVITY_TIME(activityStr);
		currentSession().update(sr);
		updateSrSlaStatus(resolvedSrId(sr), reopen ? "Work In Progress" : "Closed", activityStr);
		saveTracking(sr, newStatus, (reopen ? "Reopened: " : "Closed: ") + reason, activityStr, actor);
		return getServiceRequestDetail(resolvedSrId(sr), actor);
	}

	public Map<String, Object> addComment(
			String idOrTid, MobileTicketCommentRequest req, MobileUserClaims actor) {
		if (req == null || trim(req.getMessage()).isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "message is required");
		}
		service_request sr = requireAuthorizedSr(idOrTid, actor);
		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);
		sr.setCURRENT_STATUS_ACTIVITY_TIME(activityStr);
		currentSession().update(sr);
		service_request_tracking tr = saveTracking(sr, nonEmptyOr(sr.getSTATUS(), "New"),
				trim(req.getMessage()), activityStr, actor);
		return toTrackingMap(tr);
	}

	// ---- Helpers ----

	@SuppressWarnings("unchecked")
	private service_request requireAuthorizedSr(String idOrTid, MobileUserClaims user) {
		String key = trim(idOrTid);
		if (key.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Service request ID is required");
		}
		service_request found = null;
		if (key.chars().allMatch(Character::isDigit)) {
			found = currentSession().get(service_request.class, Integer.parseInt(key));
		}
		if (found == null) {
			Query q = currentSession().createQuery("FROM service_request WHERE T_ID = :tid");
			q.setParameter("tid", key);
			q.setMaxResults(1);
			List<service_request> rows = q.list();
			if (!rows.isEmpty()) {
				found = rows.get(0);
			}
		}
		if (found == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "service_request_not_found",
					"Service request not found");
		}
		String company = trim(user.getCompany());
		if (!company.isEmpty() && !company.equalsIgnoreCase(trim(found.getT_COMPANY()))) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have access to this service request");
		}
		boolean isEndUser = "User".equalsIgnoreCase(trim(user.getRole())) || "Employee".equalsIgnoreCase(trim(user.getRole()));
		String uname = trim(user.getUsername());
		boolean isParticipant = uname.equalsIgnoreCase(trim(found.getT_REQUESTER()))
				|| uname.equalsIgnoreCase(trim(found.getLEVEL_1_APPROVER_NAME()))
				|| uname.equalsIgnoreCase(trim(found.getLEVEL_2_APPROVER_NAME()));
		if (isEndUser && !isParticipant) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have access to this service request");
		}
		return found;
	}

	private static void requireStaffRole(MobileUserClaims user, String message) {
		String role = trim(user.getRole());
		if ("User".equalsIgnoreCase(role) || "Employee".equalsIgnoreCase(role)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", message);
		}
	}

	@SuppressWarnings("unchecked")
	private loginmaster findCompanyUser(String key, String company) {
		StringBuilder hql = new StringBuilder("FROM loginmaster WHERE (LOWER(USERNAME) = :k OR LOWER(FULL_NAME) = :k) ");
		if (!trim(company).isEmpty()) {
			hql.append("AND COMPANY = :company ");
		}
		Query q = currentSession().createQuery(hql.toString());
		q.setParameter("k", trim(key).toLowerCase(Locale.ROOT));
		if (!trim(company).isEmpty()) {
			q.setParameter("company", trim(company));
		}
		q.setMaxResults(1);
		List<loginmaster> rows = q.list();
		return rows.isEmpty() ? null : rows.get(0);
	}

	@SuppressWarnings("unchecked")
	private String findApproverByDesignation(String company, String designation) {
		if (trim(designation).isEmpty() || "NA".equalsIgnoreCase(trim(designation))) {
			return "NA";
		}
		Query q = currentSession().createQuery(
				"SELECT USERNAME FROM loginmaster WHERE COMPANY = :company AND LOWER(DESIGNATION) = :desig");
		q.setParameter("company", trim(company));
		q.setParameter("desig", trim(designation).toLowerCase(Locale.ROOT));
		q.setMaxResults(1);
		List<String> rows = q.list();
		return rows.isEmpty() ? "NA" : nonEmptyOr(rows.get(0), "NA");
	}

	@SuppressWarnings("unchecked")
	private service_request_sla_master findSrSlaMaster(String company, String priority, String severity) {
		Query q = currentSession().createQuery(
				"FROM service_request_sla_master WHERE COMPANY = :company AND PRIORITY_NAME = :priority AND SEVERITY_NAME = :severity");
		q.setParameter("company", trim(company));
		q.setParameter("priority", trim(priority));
		q.setParameter("severity", trim(severity));
		q.setMaxResults(1);
		List<service_request_sla_master> rows = q.list();
		return rows.isEmpty() ? null : rows.get(0);
	}

	private void ensureSrSlaStarted(service_request sr, String nowStr) {
		String tid = resolvedSrId(sr);
		service_request_sla existing = currentSession().get(service_request_sla.class, tid);
		service_request_sla_master rule = findSrSlaMaster(sr.getT_COMPANY(), sr.getPRIORITY(), sr.getSEVERITY());
		if (existing == null) {
			service_request_sla sla = new service_request_sla();
			sla.setTICKET_ID(tid);
			sla.setPRIORITY(nonEmptyOr(sr.getPRIORITY(), "Medium"));
			sla.setSEVERITY(nonEmptyOr(sr.getSEVERITY(), "Medium"));
			sla.setTICKET_STATUS(nonEmptyOr(sr.getSTATUS(), "Assigned"));
			sla.setSTART_DATE(nowStr);
			sla.setSERVICE_REQUEST_SLA_STATUS("In Progress");
			if (rule != null) {
				sla.setSERVICE_REQUEST_SLA_TIME(rule.getDAYS() + "d " + rule.getHOURS() + "h " + rule.getMINUTES() + "m");
				sla.setSERVICE_REQUEST_SLA_TARGET(nonEmptyOr(rule.getSERVICE_REQUEST_TARGET_TIME(), ""));
			}
			currentSession().save(sla);
		} else {
			existing.setTICKET_STATUS(nonEmptyOr(sr.getSTATUS(), existing.getTICKET_STATUS()));
			currentSession().update(existing);
		}
	}

	private void updateSrSlaStatus(String tid, String status, String nowStr) {
		service_request_sla sla = currentSession().get(service_request_sla.class, tid);
		if (sla == null) {
			return;
		}
		sla.setTICKET_STATUS(status);
		if ("Resolved".equalsIgnoreCase(status) || "Closed".equalsIgnoreCase(status)) {
			sla.setSTOP_DATE(nowStr);
			if (trim(sla.getSERVICE_REQUEST_SLA_STATUS()).isEmpty()
					|| "In Progress".equalsIgnoreCase(sla.getSERVICE_REQUEST_SLA_STATUS())) {
				sla.setSERVICE_REQUEST_SLA_STATUS("Achieved");
			}
		} else if ("Hold".equalsIgnoreCase(status)) {
			sla.setHOLD_START_DATE(nowStr);
			sla.setSERVICE_REQUEST_SLA_STATUS("On Hold");
		} else if ("Work In Progress".equalsIgnoreCase(status)) {
			if (!trim(sla.getHOLD_START_DATE()).isEmpty() && trim(sla.getHOLD_END_DATE()).isEmpty()) {
				sla.setHOLD_END_DATE(nowStr);
			}
			sla.setSERVICE_REQUEST_SLA_STATUS("In Progress");
		}
		currentSession().update(sla);
	}

	private service_request_tracking saveTracking(
			service_request sr, String status, String message, String activityDateTime, MobileUserClaims actor) {
		service_request_tracking tr = new service_request_tracking();
		tr.setSR_NO(nextId(currentSession(), "service_request_tracking", "SR_NO"));
		tr.setT_ID(resolvedSrId(sr));
		tr.setACTIVITY_DATE(activityDateTime);
		tr.setACTIVITY_DATE_TIME(activityDateTime);
		tr.setACTIVITY_NAME(actor.getUsername());
		tr.setACTIVITY_COMPANY(nonEmptyOr(actor.getCompany(), "NA"));
		tr.setCATEGORY(nonEmptyOr(sr.getT_CATEGORY(), "NA"));
		tr.setSUBCATEGORY1(nonEmptyOr(sr.getT_SUBCAT1(), "NA"));
		tr.setSUBCATEGORY2(nonEmptyOr(sr.getT_SUBCAT2(), "NA"));
		tr.setSUBJECT(nonEmptyOr(sr.getT_SUBJECT(), "NA"));
		tr.setSTATUS(status);
		tr.setPRIORITY(nonEmptyOr(sr.getPRIORITY(), "Medium"));
		tr.setSEVERITY(nonEmptyOr(sr.getSEVERITY(), "Medium"));
		tr.setMESSAGE(message);
		tr.setTICKET_RAISED_NAME(nonEmptyOr(sr.getT_REQUESTER(), actor.getUsername()));
		tr.setTICKET_RAISED_BY_COMPANY(nonEmptyOr(sr.getT_COMPANY(), "NA"));
		currentSession().save(tr);
		return tr;
	}

	private static String resolvedSrId(service_request sr) {
		String tid = trim(sr.getT_ID());
		return tid.isEmpty() ? "SR-" + sr.getT_SRNO() : tid;
	}

	private static Map<String, Object> toServiceRequestMap(service_request sr) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", sr.getT_SRNO());
		map.put("ticketId", resolvedSrId(sr));
		map.put("subject", nonEmptyOr(sr.getT_SUBJECT(), "NA"));
		map.put("description", nonEmptyOr(sr.getT_DESC(), ""));
		map.put("status", nonEmptyOr(sr.getSTATUS(), "New"));
		map.put("priority", nonEmptyOr(sr.getPRIORITY(), "Medium"));
		map.put("severity", nonEmptyOr(sr.getSEVERITY(), "Medium"));
		map.put("category", nonEmptyOr(sr.getT_CATEGORY(), "General"));
		map.put("subCategory1", nonEmptyOr(sr.getT_SUBCAT1(), "NA"));
		map.put("subCategory2", nonEmptyOr(sr.getT_SUBCAT2(), "NA"));
		map.put("requestType", nonEmptyOr(sr.getREQUEST_TYPE(), "Standard"));
		map.put("requestCost", nonEmptyOr(sr.getREQUEST_COST(), "0"));
		map.put("requester", nonEmptyOr(sr.getT_REQUESTER(), ""));
		map.put("requesterName", nonEmptyOr(sr.getT_REQUESTER_FULLNAME(), ""));
		map.put("company", nonEmptyOr(sr.getT_COMPANY(), ""));
		map.put("branch", nonEmptyOr(sr.getT_BRANCH(), "NA"));
		map.put("department", nonEmptyOr(sr.getT_DEPARTMENT(), "NA"));
		map.put("approvalLevel", nonEmptyOr(sr.getAPPROVAL_LEVEL(), "0"));
		map.put("level1Approver", nonEmptyOr(sr.getLEVEL_1_APPROVER_NAME(), "NA"));
		map.put("level1Status", nonEmptyOr(sr.getLEVEL_1_STATUS(), ""));
		map.put("level2Approver", nonEmptyOr(sr.getLEVEL_2_APPROVER_NAME(), "NA"));
		map.put("level2Status", nonEmptyOr(sr.getLEVEL_2_STATUS(), ""));
		map.put("assignedEngineer", nonEmptyOr(sr.getASSIGN_ENGG_NAME(), "NA"));
		map.put("assignedEngineerName", nonEmptyOr(sr.getASSIGN_ENGG_FULLNAME(), "NA"));
		map.put("assignedGroup", nonEmptyOr(sr.getASSIGN_ENGG_GROUP(), nonEmptyOr(sr.getASSIGNED_GROUP(), "NA")));
		map.put("date", nonEmptyOr(sr.getT_DATE(), ""));
		map.put("lastActivityTime", nonEmptyOr(sr.getCURRENT_STATUS_ACTIVITY_TIME(), ""));
		return map;
	}

	private static Map<String, Object> toTrackingMap(service_request_tracking tr) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", tr.getSR_NO());
		map.put("ticketId", nonEmptyOr(tr.getT_ID(), "NA"));
		map.put("status", nonEmptyOr(tr.getSTATUS(), "NA"));
		map.put("message", nonEmptyOr(tr.getMESSAGE(), ""));
		map.put("actor", nonEmptyOr(tr.getACTIVITY_NAME(), "NA"));
		map.put("activityDate", nonEmptyOr(tr.getACTIVITY_DATE(), ""));
		return map;
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}
}
