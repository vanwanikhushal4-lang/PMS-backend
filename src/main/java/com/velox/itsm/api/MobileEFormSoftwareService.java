package com.velox.itsm.api;

import static com.velox.itsm.api.MobileAdminSupport.nextId;
import static com.velox.itsm.api.MobileAdminSupport.optField;
import static com.velox.itsm.api.MobileAdminSupport.reqField;
import static com.velox.itsm.api.MobileAdminSupport.requireEntity;
import static com.velox.itsm.api.MobileApiResponses.nonEmptyOr;
import static com.velox.itsm.api.MobileApiResponses.trim;
import static com.velox.itsm.api.MobileEFormAccessService.isEFormAdminOrApprover;
import static com.velox.itsm.api.MobileEFormAccessService.requireApprover;

import java.time.LocalDate;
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

import com.velox.itsm.model.EFORM_ACTIVITY_LOG;
import com.velox.itsm.model.EFORM_REQUEST_TRACKING;
import com.velox.itsm.model.SOFTWARE_RELEASE;
import com.velox.itsm.model.SOFTWARE_REQUEST;
import com.velox.itsm.model.SOFTWARE_TRANSFER;
import com.velox.itsm.model.USER_SOFTWARE_MAP;

/**
 * Software Requests, Releases, Transfers, and User Software Inventory under /api/mobile/eforms.
 */
@Service
@Transactional
public class MobileEFormSoftwareService {

	private static final DateTimeFormatter DATE_TIME_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
	private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

	private final SessionFactory sessionFactory;

	public MobileEFormSoftwareService(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	// -----------------------------------------------------------------------
	// User Software Inventory (USER_SOFTWARE_MAP)
	// -----------------------------------------------------------------------

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listMySoftware(String usernameFilter, MobileUserClaims user) {
		String targetUser = (isEFormAdminOrApprover(user) && !trim(usernameFilter).isEmpty())
				? trim(usernameFilter)
				: trim(user.getUsername());
		Query query = currentSession().createQuery(
				"FROM USER_SOFTWARE_MAP WHERE USERNAME = :uname ORDER BY SRNO DESC");
		query.setParameter("uname", targetUser);
		List<USER_SOFTWARE_MAP> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (USER_SOFTWARE_MAP row : rows) {
			out.add(toUserSoftwareMap(row));
		}
		return out;
	}

	public Map<String, Object> createUserSoftwareMapping(Map<String, Object> body, MobileUserClaims user) {
		requireApprover(user);
		USER_SOFTWARE_MAP map = new USER_SOFTWARE_MAP();
		map.setSRNO(nextId(currentSession(), "USER_SOFTWARE_MAP", "SRNO"));
		map.setUSERNAME(reqField(body, "username"));
		map.setPRODUCT_NAME(reqField(body, "productName"));
		map.setPROJECT_ID(optField(body, "projectId", "NA"));
		map.setASSET_CODE(optField(body, "assetCode", "NA"));
		map.setAPPLIED_DATE(optField(body, "appliedDate", LocalDate.now().format(DATE_FMT)));
		map.setSTATUS(optField(body, "status", "Active"));
		currentSession().save(map);
		return toUserSoftwareMap(map);
	}

	// -----------------------------------------------------------------------
	// Software Requests (SOFTWARE_REQUEST)
	// -----------------------------------------------------------------------

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listSoftwareRequests(
			String scope, String statusFilter, MobileUserClaims user) {
		String normScope = trim(scope).toLowerCase(Locale.ROOT);
		String uname = trim(user.getUsername());
		boolean elevated = isEFormAdminOrApprover(user);

		StringBuilder hql = new StringBuilder("FROM SOFTWARE_REQUEST WHERE 1=1 ");
		if ("mine".equals(normScope) || (!elevated && normScope.isEmpty())) {
			hql.append("AND T_REQUESTER = :uname ");
		} else if ("compliance-pending".equals(normScope)) {
			hql.append("AND STATUS = 'Pending For IT Compliance' ");
		} else if ("manager-pending".equals(normScope)) {
			hql.append("AND STATUS = 'Pending For Managers Approval' ");
		} else if ("support-pending".equals(normScope)) {
			hql.append("AND STATUS = 'Pending For Remote Support' ");
		} else if ("closed".equals(normScope)) {
			hql.append("AND STATUS = 'Closed' ");
		} else if ("reopen".equals(normScope)) {
			hql.append("AND STATUS = 'Re-Opened' ");
		}
		if (!trim(statusFilter).isEmpty()) {
			hql.append("AND STATUS = :status ");
		}
		hql.append("ORDER BY SRNO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (hql.indexOf(":uname") >= 0) {
			query.setParameter("uname", uname);
		}
		if (!trim(statusFilter).isEmpty()) {
			query.setParameter("status", trim(statusFilter));
		}
		List<SOFTWARE_REQUEST> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (SOFTWARE_REQUEST row : rows) {
			out.add(toSoftwareRequestMap(row));
		}
		return out;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getSoftwareRequest(int id, MobileUserClaims user) {
		SOFTWARE_REQUEST req = requireEntity(currentSession(), SOFTWARE_REQUEST.class, id,
				"Software request not found");
		requireRequesterOrApprover(req.getT_REQUESTER(), user, "software request");
		Map<String, Object> map = toSoftwareRequestMap(req);
		attachEformAudit(map, nonEmptyOr(req.getT_ID(), "SWR-" + id));
		return map;
	}

	public Map<String, Object> createSoftwareRequest(Map<String, Object> body, MobileUserClaims user) {
		int srno = nextId(currentSession(), "SOFTWARE_REQUEST", "SRNO");
		String tId = optField(body, "ticketId", "SWR-" + srno);
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		boolean free = "free".equalsIgnoreCase(optField(body, "category", "Paid"));
		String initialStatus = optField(body, "status",
				free ? "Pending For IT Compliance" : "Pending For Managers Approval");

		SOFTWARE_REQUEST sr = new SOFTWARE_REQUEST();
		sr.setSRNO(srno);
		sr.setT_ID(tId);
		sr.setP_ID(optField(body, "pid", tId));
		sr.setSTATUS(initialStatus);
		sr.setRAISED_DATE(nowStr);
		sr.setT_REQUESTER(nonEmptyOr(user.getUsername(), actor));
		sr.setT_REQUESTER_FULLNAME(actor);
		sr.setT_COMPANY(nonEmptyOr(user.getCompany(), optField(body, "company", "Velox")));
		sr.setT_BRANCH(nonEmptyOr(user.getBranch(), optField(body, "branch", "NA")));
		sr.setT_DEPARTMENT(nonEmptyOr(user.getDepartment(), optField(body, "department", "NA")));
		sr.setT_PHONE(optField(body, "phone", "NA"));
		sr.setEMAIL_ID(optField(body, "email", "NA"));
		sr.setS_NAME(reqField(body, "softwareName"));
		sr.setS_COST(optField(body, "softwareCost", "0"));
		sr.setS_PERIOD(optField(body, "period", "NA"));
		sr.setCATEGORY(optField(body, "category", "Paid"));
		sr.setSUB_CATEGORY(optField(body, "subCategory", "Standard"));
		sr.setASSET_TAG(optField(body, "assetTag", "NA"));
		sr.setASSET_NAME(optField(body, "assetName", "NA"));
		sr.setIP_ADDRESS(optField(body, "ipAddress", "NA"));
		sr.setGROUPNAME(optField(body, "groupName", "NA"));
		sr.setPRIORITY(optField(body, "priority", "Medium"));
		sr.setSEVERITY(optField(body, "severity", "Medium"));
		sr.setT_DESC(reqField(body, "description"));
		currentSession().save(sr);

		appendEformAudit(tId, "SoftwareRequest", initialStatus, "Software request submitted",
				user, sr.getPRIORITY(), sr.getSEVERITY(), sr.getT_REQUESTER_FULLNAME(), sr.getT_COMPANY());
		return toSoftwareRequestMap(sr);
	}

	public Map<String, Object> complianceReviewSoftwareRequest(
			int id, Map<String, Object> body, MobileUserClaims user) {
		requireApprover(user);
		SOFTWARE_REQUEST sr = requireEntity(currentSession(), SOFTWARE_REQUEST.class, id,
				"Software request not found");
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String note = optField(body, "note", "");

		sr.setIT_COMPIANCE_APPROVAL_NAME(user.getUsername());
		sr.setIT_COMPIANCE_APPROVAL_NAME_FULLNAME(actor);
		sr.setIT_COMPIANCE_APPROVAL_DATE(nowStr);
		sr.setIT_COMPIANCE_APPROVAL_DESC(note);

		if ("approve".equals(decision)) {
			sr.setSTATUS(optField(body, "nextStatus", "Pending For Managers Approval"));
			appendEformAudit(sr.getT_ID(), "SoftwareRequest", sr.getSTATUS(),
					note.isEmpty() ? "Approved by IT Compliance" : note,
					user, sr.getPRIORITY(), sr.getSEVERITY(), sr.getT_REQUESTER_FULLNAME(), sr.getT_COMPANY());
		} else if ("reject".equals(decision)) {
			String reason = reqField(body, "reason");
			sr.setSTATUS("Rejected By IT Compliance");
			sr.setIT_COMPIANCE_APPROVAL_DESC(reason);
			appendEformAudit(sr.getT_ID(), "SoftwareRequest", sr.getSTATUS(), reason,
					user, sr.getPRIORITY(), sr.getSEVERITY(), sr.getT_REQUESTER_FULLNAME(), sr.getT_COMPANY());
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(sr);
		return toSoftwareRequestMap(sr);
	}

	public Map<String, Object> managerReviewSoftwareRequest(
			int id, Map<String, Object> body, MobileUserClaims user) {
		requireApprover(user);
		SOFTWARE_REQUEST sr = requireEntity(currentSession(), SOFTWARE_REQUEST.class, id,
				"Software request not found");
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String note = optField(body, "note", "");

		sr.setAPPROVAR_NAME(user.getUsername());
		sr.setAPPROVAR_NAME_FULLNAME(actor);
		sr.setAPPROVAR_DATE(nowStr);
		sr.setAPPROVAL_NOTE(note);

		if ("approve".equals(decision)) {
			sr.setSTATUS(optField(body, "nextStatus", "Pending For Remote Support"));
			appendEformAudit(sr.getT_ID(), "SoftwareRequest", sr.getSTATUS(),
					note.isEmpty() ? "Approved by Manager" : note,
					user, sr.getPRIORITY(), sr.getSEVERITY(), sr.getT_REQUESTER_FULLNAME(), sr.getT_COMPANY());
		} else if ("reject".equals(decision)) {
			String reason = reqField(body, "reason");
			sr.setSTATUS("Rejected By Manager");
			sr.setAPPROVAL_NOTE(reason);
			appendEformAudit(sr.getT_ID(), "SoftwareRequest", sr.getSTATUS(), reason,
					user, sr.getPRIORITY(), sr.getSEVERITY(), sr.getT_REQUESTER_FULLNAME(), sr.getT_COMPANY());
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(sr);
		return toSoftwareRequestMap(sr);
	}

	public Map<String, Object> supportResolveSoftwareRequest(
			int id, Map<String, Object> body, MobileUserClaims user) {
		requireApprover(user);
		SOFTWARE_REQUEST sr = requireEntity(currentSession(), SOFTWARE_REQUEST.class, id,
				"Software request not found");
		String decision = optField(body, "decision", "resolve").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String notes = optField(body, "note", "Installed by Remote Support");

		sr.setRT_APPROVAL(user.getUsername());
		sr.setRT_APPROVAL_FULLNAME(actor);
		sr.setRT_APPROVAL_DATE(nowStr);
		sr.setRT_APPROVAL_DESCRIPTION(notes);
		String licenseKey = optField(body, "licenseKey", "");
		if (!licenseKey.isEmpty()) {
			sr.setLISENCE_KEY(licenseKey);
		}

		if ("reject".equals(decision)) {
			String reason = reqField(body, "reason");
			sr.setSTATUS("Rejected By Remote Support");
			sr.setRT_APPROVAL_DESCRIPTION(reason);
			appendEformAudit(sr.getT_ID(), "SoftwareRequest", sr.getSTATUS(), reason,
					user, sr.getPRIORITY(), sr.getSEVERITY(), sr.getT_REQUESTER_FULLNAME(), sr.getT_COMPANY());
		} else {
			sr.setSTATUS(optField(body, "status", "Resolved"));
			appendEformAudit(sr.getT_ID(), "SoftwareRequest", sr.getSTATUS(), notes,
					user, sr.getPRIORITY(), sr.getSEVERITY(), sr.getT_REQUESTER_FULLNAME(), sr.getT_COMPANY());

			USER_SOFTWARE_MAP inv = new USER_SOFTWARE_MAP();
			inv.setSRNO(nextId(currentSession(), "USER_SOFTWARE_MAP", "SRNO"));
			inv.setUSERNAME(nonEmptyOr(sr.getT_REQUESTER(), actor));
			inv.setPRODUCT_NAME(nonEmptyOr(sr.getS_NAME(), "NA"));
			inv.setPROJECT_ID(nonEmptyOr(sr.getP_ID(), sr.getT_ID()));
			inv.setASSET_CODE(nonEmptyOr(sr.getASSET_TAG(), "NA"));
			inv.setAPPLIED_DATE(LocalDate.now().format(DATE_FMT));
			inv.setSTATUS("Active");
			currentSession().save(inv);
		}
		currentSession().update(sr);
		return toSoftwareRequestMap(sr);
	}

	public Map<String, Object> closeSoftwareRequest(int id, Map<String, Object> body, MobileUserClaims user) {
		SOFTWARE_REQUEST sr = requireEntity(currentSession(), SOFTWARE_REQUEST.class, id,
				"Software request not found");
		requireRequesterOrApprover(sr.getT_REQUESTER(), user, "software request");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String reason = optField(body, "reason", "Closed by requester");

		sr.setSTATUS("Closed");
		sr.setCLOSED_BY(user.getUsername());
		sr.setCLOSED_BY_FULLNAME(actor);
		sr.setCLOSED_DATE(LocalDateTime.now().format(DATE_TIME_FMT));
		sr.setCLOSED_REASON(reason);
		currentSession().update(sr);

		appendEformAudit(sr.getT_ID(), "SoftwareRequest", "Closed", reason,
				user, sr.getPRIORITY(), sr.getSEVERITY(), sr.getT_REQUESTER_FULLNAME(), sr.getT_COMPANY());
		return toSoftwareRequestMap(sr);
	}

	public Map<String, Object> reopenSoftwareRequest(int id, Map<String, Object> body, MobileUserClaims user) {
		SOFTWARE_REQUEST sr = requireEntity(currentSession(), SOFTWARE_REQUEST.class, id,
				"Software request not found");
		requireRequesterOrApprover(sr.getT_REQUESTER(), user, "software request");
		String reason = reqField(body, "reason");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		sr.setSTATUS("Re-Opened");
		sr.setRE_OPENED_BY(user.getUsername());
		sr.setRE_OPENED_BY_FULLNAME(actor);
		sr.setRE_OPENED_DATE(LocalDateTime.now().format(DATE_TIME_FMT));
		currentSession().update(sr);

		appendEformAudit(sr.getT_ID(), "SoftwareRequest", "Re-Opened", reason,
				user, sr.getPRIORITY(), sr.getSEVERITY(), sr.getT_REQUESTER_FULLNAME(), sr.getT_COMPANY());
		return toSoftwareRequestMap(sr);
	}

	// -----------------------------------------------------------------------
	// Software Releases (SOFTWARE_RELEASE)
	// -----------------------------------------------------------------------

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listSoftwareReleases(
			String scope, String statusFilter, MobileUserClaims user) {
		String normScope = trim(scope).toLowerCase(Locale.ROOT);
		String uname = trim(user.getUsername());
		boolean elevated = isEFormAdminOrApprover(user);

		StringBuilder hql = new StringBuilder("FROM SOFTWARE_RELEASE WHERE 1=1 ");
		if ("mine".equals(normScope) || (!elevated && normScope.isEmpty())) {
			hql.append("AND T_REQUESTER = :uname ");
		} else if ("manager-pending".equals(normScope)) {
			hql.append("AND STATUS = 'Pending For Managers Approval' ");
		} else if ("compliance-pending".equals(normScope)) {
			hql.append("AND STATUS = 'Pending For IT Compliance' ");
		} else if ("support-pending".equals(normScope)) {
			hql.append("AND STATUS = 'Pending For Remote Support' ");
		} else if ("nt-pending".equals(normScope)) {
			hql.append("AND STATUS = 'Pending For NT Team' ");
		} else if ("mail-pending".equals(normScope)) {
			hql.append("AND STATUS = 'Pending For Mail Admin' ");
		}
		if (!trim(statusFilter).isEmpty()) {
			hql.append("AND STATUS = :status ");
		}
		hql.append("ORDER BY SRNO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (hql.indexOf(":uname") >= 0) {
			query.setParameter("uname", uname);
		}
		if (!trim(statusFilter).isEmpty()) {
			query.setParameter("status", trim(statusFilter));
		}
		List<SOFTWARE_RELEASE> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (SOFTWARE_RELEASE row : rows) {
			out.add(toSoftwareReleaseMap(row));
		}
		return out;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getSoftwareRelease(int id, MobileUserClaims user) {
		SOFTWARE_RELEASE rel = requireEntity(currentSession(), SOFTWARE_RELEASE.class, id,
				"Software release request not found");
		requireRequesterOrApprover(rel.getT_REQUESTER(), user, "software release");
		Map<String, Object> map = toSoftwareReleaseMap(rel);
		attachEformAudit(map, nonEmptyOr(rel.getT_ID(), "REL-" + id));
		return map;
	}

	public Map<String, Object> createSoftwareRelease(Map<String, Object> body, MobileUserClaims user) {
		int srno = nextId(currentSession(), "SOFTWARE_RELEASE", "SRNO");
		String tId = optField(body, "ticketId", "REL-" + srno);
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		SOFTWARE_RELEASE rel = new SOFTWARE_RELEASE();
		rel.setSRNO(srno);
		rel.setT_ID(tId);
		rel.setPID(optField(body, "pid", tId));
		rel.setSTATUS("Pending For Managers Approval");
		rel.setRAISED_DATE(nowStr);
		rel.setAPPLIED_DATE(LocalDate.now().format(DATE_FMT));
		rel.setT_REQUESTER(nonEmptyOr(user.getUsername(), actor));
		rel.setT_REQUESTER_FULLNAME(actor);
		rel.setT_COMPANY(nonEmptyOr(user.getCompany(), optField(body, "company", "Velox")));
		rel.setT_BRANCH(nonEmptyOr(user.getBranch(), optField(body, "branch", "NA")));
		rel.setT_DEPARTMENT(nonEmptyOr(user.getDepartment(), optField(body, "department", "NA")));
		rel.setS_NAME(reqField(body, "softwareName"));
		rel.setASSET_CODE(optField(body, "assetCode", "NA"));
		rel.setREQUEST_CATEGORY(optField(body, "requestCategory", "Release"));
		rel.setPRIORITY(optField(body, "priority", "Medium"));
		rel.setSEVERITY(optField(body, "severity", "Medium"));
		rel.setT_DESC(reqField(body, "description"));
		currentSession().save(rel);

		appendEformAudit(tId, "SoftwareRelease", rel.getSTATUS(), "Software release request submitted",
				user, rel.getPRIORITY(), rel.getSEVERITY(), rel.getT_REQUESTER_FULLNAME(), rel.getT_COMPANY());
		return toSoftwareReleaseMap(rel);
	}

	public Map<String, Object> reviewSoftwareRelease(int id, Map<String, Object> body, MobileUserClaims user) {
		requireApprover(user);
		SOFTWARE_RELEASE rel = requireEntity(currentSession(), SOFTWARE_RELEASE.class, id,
				"Software release request not found");
		String stage = optField(body, "stage", "manager").toLowerCase(Locale.ROOT);
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String note = optField(body, "note", "");
		boolean approved = "approve".equals(decision) || "resolve".equals(decision);

		switch (stage) {
			case "manager":
				rel.setAPPROVAR_NAME(user.getUsername());
				rel.setAPPROVAR_NAME_FULLNAME(actor);
				rel.setAPPROVAR_DATE(nowStr);
				rel.setAPPROVAL_NOTE(note);
				rel.setSTATUS(approved ? optField(body, "nextStatus", "Pending For Remote Support") : "Rejected By Manager");
				break;
			case "compliance":
				rel.setIT_COMPIANCE_APPROVAL_NAME(user.getUsername());
				rel.setIT_COMPIANCE_APPROVAL_NAME_FULLNAME(actor);
				rel.setIT_COMPIANCE_APPROVAL_DATE(nowStr);
				rel.setIT_COMPIANCE_APPROVAL_DESC(note);
				rel.setSTATUS(approved ? optField(body, "nextStatus", "Pending For Remote Support") : "Rejected By IT Compliance");
				break;
			case "nt":
				rel.setNT_APPROVER_NAME(user.getUsername());
				rel.setNT_APPROVER_FULLNAME(actor);
				rel.setNT_APPROVER_DATE(nowStr);
				rel.setNT_DESCRIPTION(note);
				rel.setSTATUS(approved ? optField(body, "nextStatus", "Resolved") : "Rejected By NT Team");
				break;
			case "mail":
				rel.setMAIL_APPROVER_NAME(user.getUsername());
				rel.setMAIL_APPROVER_FULLNAME(actor);
				rel.setMAIL_APPROVER_DATE(nowStr);
				rel.setMAIL_DESCRIPTION(note);
				rel.setSTATUS(approved ? optField(body, "nextStatus", "Resolved") : "Rejected By Mail Admin");
				break;
			case "support":
				rel.setRT_APPROVAL(user.getUsername());
				rel.setRT_APPROVAL_FULLNAME(actor);
				rel.setRT_APPROVAL_DATE(nowStr);
				rel.setRT_APPROVAL_DESCRIPTION(note);
				rel.setSTATUS(approved ? optField(body, "nextStatus", "Resolved") : "Rejected By Remote Support");
				break;
			default:
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_stage",
						"stage must be manager, compliance, support, nt, or mail");
		}
		if (!approved) {
			String reason = optField(body, "reason", note);
			if (reason.isEmpty()) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
						"reason is required when rejecting");
			}
			appendEformAudit(rel.getT_ID(), "SoftwareRelease", rel.getSTATUS(), reason,
					user, rel.getPRIORITY(), rel.getSEVERITY(), rel.getT_REQUESTER_FULLNAME(), rel.getT_COMPANY());
		} else {
			appendEformAudit(rel.getT_ID(), "SoftwareRelease", rel.getSTATUS(),
					note.isEmpty() ? ("Approved at stage " + stage) : note,
					user, rel.getPRIORITY(), rel.getSEVERITY(), rel.getT_REQUESTER_FULLNAME(), rel.getT_COMPANY());
		}
		currentSession().update(rel);
		return toSoftwareReleaseMap(rel);
	}

	public Map<String, Object> resolveSoftwareRelease(int id, Map<String, Object> body, MobileUserClaims user) {
		requireApprover(user);
		SOFTWARE_RELEASE rel = requireEntity(currentSession(), SOFTWARE_RELEASE.class, id,
				"Software release request not found");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String note = optField(body, "note", "Software released");

		rel.setSTATUS("Resolved");
		rel.setRT_APPROVAL(user.getUsername());
		rel.setRT_APPROVAL_FULLNAME(actor);
		rel.setRT_APPROVAL_DATE(LocalDateTime.now().format(DATE_TIME_FMT));
		rel.setRT_APPROVAL_DESCRIPTION(note);
		currentSession().update(rel);

		Query releaseMap = currentSession().createQuery(
				"UPDATE USER_SOFTWARE_MAP SET STATUS = 'Released' WHERE USERNAME = :uname AND PRODUCT_NAME = :prod");
		releaseMap.setParameter("uname", trim(rel.getT_REQUESTER()));
		releaseMap.setParameter("prod", trim(rel.getS_NAME()));
		releaseMap.executeUpdate();

		appendEformAudit(rel.getT_ID(), "SoftwareRelease", "Resolved", note,
				user, rel.getPRIORITY(), rel.getSEVERITY(), rel.getT_REQUESTER_FULLNAME(), rel.getT_COMPANY());
		return toSoftwareReleaseMap(rel);
	}

	public Map<String, Object> closeSoftwareRelease(int id, Map<String, Object> body, MobileUserClaims user) {
		SOFTWARE_RELEASE rel = requireEntity(currentSession(), SOFTWARE_RELEASE.class, id,
				"Software release request not found");
		requireRequesterOrApprover(rel.getT_REQUESTER(), user, "software release");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String reason = optField(body, "reason", "Closed by requester");

		rel.setSTATUS("Closed");
		rel.setCLOSED_BY(user.getUsername());
		rel.setCLOSED_BY_FULLNAME(actor);
		rel.setCLOSED_DATE(LocalDateTime.now().format(DATE_TIME_FMT));
		rel.setCLOSE_REASON(reason);
		currentSession().update(rel);

		appendEformAudit(rel.getT_ID(), "SoftwareRelease", "Closed", reason,
				user, rel.getPRIORITY(), rel.getSEVERITY(), rel.getT_REQUESTER_FULLNAME(), rel.getT_COMPANY());
		return toSoftwareReleaseMap(rel);
	}

	public Map<String, Object> reopenSoftwareRelease(int id, Map<String, Object> body, MobileUserClaims user) {
		SOFTWARE_RELEASE rel = requireEntity(currentSession(), SOFTWARE_RELEASE.class, id,
				"Software release request not found");
		requireRequesterOrApprover(rel.getT_REQUESTER(), user, "software release");
		String reason = reqField(body, "reason");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		rel.setSTATUS("Re-Opened");
		rel.setRE_OPENED_BY(user.getUsername());
		rel.setRE_OPENED_BY_FULLNAME(actor);
		rel.setRE_OPENED_DATE(LocalDateTime.now().format(DATE_TIME_FMT));
		currentSession().update(rel);

		appendEformAudit(rel.getT_ID(), "SoftwareRelease", "Re-Opened", reason,
				user, rel.getPRIORITY(), rel.getSEVERITY(), rel.getT_REQUESTER_FULLNAME(), rel.getT_COMPANY());
		return toSoftwareReleaseMap(rel);
	}

	// -----------------------------------------------------------------------
	// Software Transfers (SOFTWARE_TRANSFER)
	// -----------------------------------------------------------------------

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listSoftwareTransfers(
			String scope, String statusFilter, MobileUserClaims user) {
		String normScope = trim(scope).toLowerCase(Locale.ROOT);
		String uname = trim(user.getUsername());
		boolean elevated = isEFormAdminOrApprover(user);

		StringBuilder hql = new StringBuilder("FROM SOFTWARE_TRANSFER WHERE 1=1 ");
		if ("mine".equals(normScope) || (!elevated && normScope.isEmpty())) {
			hql.append("AND (T_REQUESTER = :uname OR TO_EMPLOYEE = :uname) ");
		} else if ("manager-pending".equals(normScope)) {
			hql.append("AND STATUS IN ('Pending For Managers Approval','Pending For Recipient Manager Approval') ");
		} else if ("support-pending".equals(normScope)) {
			hql.append("AND STATUS = 'Pending For Remote Support' ");
		}
		if (!trim(statusFilter).isEmpty()) {
			hql.append("AND STATUS = :status ");
		}
		hql.append("ORDER BY SRNO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (hql.indexOf(":uname") >= 0) {
			query.setParameter("uname", uname);
		}
		if (!trim(statusFilter).isEmpty()) {
			query.setParameter("status", trim(statusFilter));
		}
		List<SOFTWARE_TRANSFER> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (SOFTWARE_TRANSFER row : rows) {
			out.add(toSoftwareTransferMap(row));
		}
		return out;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getSoftwareTransfer(int id, MobileUserClaims user) {
		SOFTWARE_TRANSFER tr = requireEntity(currentSession(), SOFTWARE_TRANSFER.class, id,
				"Software transfer request not found");
		String uname = trim(user.getUsername());
		if (!isEFormAdminOrApprover(user)
				&& !uname.equalsIgnoreCase(trim(tr.getT_REQUESTER()))
				&& !uname.equalsIgnoreCase(trim(tr.getTO_EMPLOYEE()))) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have access to this software transfer");
		}
		Map<String, Object> map = toSoftwareTransferMap(tr);
		attachEformAudit(map, nonEmptyOr(tr.getT_ID(), "TRF-" + id));
		return map;
	}

	public Map<String, Object> createSoftwareTransfer(Map<String, Object> body, MobileUserClaims user) {
		int srno = nextId(currentSession(), "SOFTWARE_TRANSFER", "SRNO");
		String tId = optField(body, "ticketId", "TRF-" + srno);
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		SOFTWARE_TRANSFER tr = new SOFTWARE_TRANSFER();
		tr.setSRNO(srno);
		tr.setT_ID(tId);
		tr.setP_ID(optField(body, "pid", tId));
		tr.setSTATUS("Pending For Managers Approval");
		tr.setRAISED_DATE(nowStr);
		tr.setT_REQUESTER(nonEmptyOr(user.getUsername(), actor));
		tr.setT_REQUESTER_FULLNAME(actor);
		tr.setT_COMPANY(nonEmptyOr(user.getCompany(), optField(body, "company", "Velox")));
		tr.setT_BRANCH(nonEmptyOr(user.getBranch(), optField(body, "branch", "NA")));
		tr.setT_DEPARTMENT(nonEmptyOr(user.getDepartment(), optField(body, "department", "NA")));
		tr.setS_NAME(reqField(body, "softwareName"));
		tr.setTO_EMPLOYEE(reqField(body, "toEmployee"));
		tr.setASSET_TAG(optField(body, "assetTag", "NA"));
		tr.setNEW_ASSET_CODE(optField(body, "newAssetCode", "NA"));
		tr.setREQUEST_CATREGORY(optField(body, "requestCategory", "Transfer"));
		tr.setPRIORITY(optField(body, "priority", "Medium"));
		tr.setSEVERITY(optField(body, "severity", "Medium"));
		tr.setDESCRIPTION(reqField(body, "description"));
		currentSession().save(tr);

		appendEformAudit(tId, "SoftwareTransfer", tr.getSTATUS(), "Software transfer request submitted",
				user, tr.getPRIORITY(), tr.getSEVERITY(), tr.getT_REQUESTER_FULLNAME(), tr.getT_COMPANY());
		return toSoftwareTransferMap(tr);
	}

	public Map<String, Object> reviewSoftwareTransfer(int id, Map<String, Object> body, MobileUserClaims user) {
		requireApprover(user);
		SOFTWARE_TRANSFER tr = requireEntity(currentSession(), SOFTWARE_TRANSFER.class, id,
				"Software transfer request not found");
		String stage = optField(body, "stage", "manager").toLowerCase(Locale.ROOT);
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String note = optField(body, "note", "");
		boolean approved = "approve".equals(decision) || "resolve".equals(decision);

		switch (stage) {
			case "manager":
				tr.setAPPROVAR_NAME(user.getUsername());
				tr.setAPPROVAR_NAME_FULLNAME(actor);
				tr.setAPPROVAR_DATE(nowStr);
				tr.setAPPROVAL_NOTE(note);
				tr.setSTATUS(approved ? optField(body, "nextStatus", "Pending For Recipient Manager Approval")
						: "Rejected By Manager");
				break;
			case "second_manager":
				tr.setTO_EMP_APPROVAR_NAME(user.getUsername());
				tr.setTO_EMP_APPROVAR_NAME_FULLNAME(actor);
				tr.setTO_EMP_APPROVAR_DATE(nowStr);
				tr.setTO_EMP_APPROVAR_NOTE(note);
				tr.setSTATUS(approved ? optField(body, "nextStatus", "Pending For Remote Support")
						: "Rejected By Recipient Manager");
				break;
			case "compliance":
				tr.setIT_COMPIANCE_APPROVAL_NAME(user.getUsername());
				tr.setIT_COMPIANCE_APPROVAL_NAME_FULLNAME(actor);
				tr.setIT_COMPIANCE_APPROVAL_DATE(nowStr);
				tr.setIT_COMPIANCE_APPROVAL_DESC(note);
				tr.setSTATUS(approved ? optField(body, "nextStatus", "Pending For Remote Support")
						: "Rejected By IT Compliance");
				break;
			case "support":
				tr.setRT_APPROVAL(user.getUsername());
				tr.setRT_APPROVAL_FULLNAME(actor);
				tr.setRT_APPROVAL_DATE(nowStr);
				tr.setRT_APPROVAL_DESCRIPTION(note);
				tr.setSTATUS(approved ? optField(body, "nextStatus", "Resolved") : "Rejected By Remote Support");
				break;
			default:
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_stage",
						"stage must be manager, second_manager, compliance, or support");
		}
		String auditMsg = approved ? (note.isEmpty() ? "Approved at stage " + stage : note) : reqField(body, "reason");
		appendEformAudit(tr.getT_ID(), "SoftwareTransfer", tr.getSTATUS(), auditMsg,
				user, tr.getPRIORITY(), tr.getSEVERITY(), tr.getT_REQUESTER_FULLNAME(), tr.getT_COMPANY());
		currentSession().update(tr);
		return toSoftwareTransferMap(tr);
	}

	public Map<String, Object> closeSoftwareTransfer(int id, Map<String, Object> body, MobileUserClaims user) {
		SOFTWARE_TRANSFER tr = requireEntity(currentSession(), SOFTWARE_TRANSFER.class, id,
				"Software transfer request not found");
		requireRequesterOrApprover(tr.getT_REQUESTER(), user, "software transfer");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String reason = optField(body, "reason", "Closed by requester");

		tr.setSTATUS("Closed");
		tr.setCLOSED_BY(user.getUsername());
		tr.setCLOSED_BY_FULLNAME(actor);
		tr.setCLOSED_DATE(LocalDateTime.now().format(DATE_TIME_FMT));
		tr.setCLOSED_REASON(reason);
		currentSession().update(tr);

		appendEformAudit(tr.getT_ID(), "SoftwareTransfer", "Closed", reason,
				user, tr.getPRIORITY(), tr.getSEVERITY(), tr.getT_REQUESTER_FULLNAME(), tr.getT_COMPANY());
		return toSoftwareTransferMap(tr);
	}

	public Map<String, Object> reopenSoftwareTransfer(int id, Map<String, Object> body, MobileUserClaims user) {
		SOFTWARE_TRANSFER tr = requireEntity(currentSession(), SOFTWARE_TRANSFER.class, id,
				"Software transfer request not found");
		requireRequesterOrApprover(tr.getT_REQUESTER(), user, "software transfer");
		String reason = reqField(body, "reason");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		tr.setSTATUS("Re-Opened");
		tr.setRE_OPENED_BY(user.getUsername());
		tr.setRE_OPENED_BY_FULLNAME(actor);
		tr.setRE_OPENED_DATE(LocalDateTime.now().format(DATE_TIME_FMT));
		currentSession().update(tr);

		appendEformAudit(tr.getT_ID(), "SoftwareTransfer", "Re-Opened", reason,
				user, tr.getPRIORITY(), tr.getSEVERITY(), tr.getT_REQUESTER_FULLNAME(), tr.getT_COMPANY());
		return toSoftwareTransferMap(tr);
	}

	// -----------------------------------------------------------------------
	// Shared Audit & Mappers
	// -----------------------------------------------------------------------

	@SuppressWarnings("unchecked")
	private void attachEformAudit(Map<String, Object> target, String ticketId) {
		Query logQ = currentSession().createQuery(
				"FROM EFORM_ACTIVITY_LOG WHERE T_ID = :tid ORDER BY SR_NO DESC");
		logQ.setParameter("tid", ticketId);
		List<EFORM_ACTIVITY_LOG> logs = logQ.list();
		List<Map<String, Object>> activityLog = new ArrayList<>(logs.size());
		for (EFORM_ACTIVITY_LOG l : logs) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("id", l.getSR_NO());
			item.put("status", nonEmptyOr(l.getSTATUS(), "NA"));
			item.put("changedBy", nonEmptyOr(l.getT_CHANGEBY(), "NA"));
			item.put("role", nonEmptyOr(l.getROLE_TYPE(), "NA"));
			item.put("dateTime", nonEmptyOr(l.getT_DATETIME(), ""));
			item.put("description", nonEmptyOr(l.getT_DESC(), ""));
			activityLog.add(item);
		}
		target.put("activityLog", activityLog);

		Query trkQ = currentSession().createQuery(
				"FROM EFORM_REQUEST_TRACKING WHERE T_ID = :tid ORDER BY SR_NO DESC");
		trkQ.setParameter("tid", ticketId);
		List<EFORM_REQUEST_TRACKING> tracks = trkQ.list();
		List<Map<String, Object>> tracking = new ArrayList<>(tracks.size());
		for (EFORM_REQUEST_TRACKING t : tracks) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("id", t.getSR_NO());
			item.put("status", nonEmptyOr(t.getSTATUS(), "NA"));
			item.put("actor", nonEmptyOr(t.getACTIVITY_NAME(), "NA"));
			item.put("dateTime", nonEmptyOr(t.getACTIVITY_DATE_TIME(), ""));
			item.put("message", nonEmptyOr(t.getMESSAGE(), ""));
			tracking.add(item);
		}
		target.put("tracking", tracking);
	}

	private void appendEformAudit(
			String ticketId, String ticketType, String status, String message,
			MobileUserClaims user, String priority, String severity, String raisedByName, String raisedByCompany) {
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String dateOnly = LocalDate.now().format(DATE_FMT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		EFORM_ACTIVITY_LOG log = new EFORM_ACTIVITY_LOG();
		log.setSR_NO(nextId(currentSession(), "EFORM_ACTIVITY_LOG", "SR_NO"));
		log.setT_ID(ticketId);
		log.setTICKET_TYPE(ticketType);
		log.setSTATUS(status);
		log.setT_DATETIME(nowStr);
		log.setT_CHANGEBY(actor);
		log.setROLE_TYPE(nonEmptyOr(user.getRole(), "User"));
		log.setT_DESC(message);
		log.setT_COMPANY(nonEmptyOr(user.getCompany(), "Velox"));
		log.setT_FULLNAME(actor);
		log.setPRIORITY(priority);
		log.setSEVERITY(severity);
		currentSession().save(log);

		EFORM_REQUEST_TRACKING trk = new EFORM_REQUEST_TRACKING();
		trk.setSR_NO(nextId(currentSession(), "EFORM_REQUEST_TRACKING", "SR_NO"));
		trk.setT_ID(ticketId);
		trk.setTICKET_TYPE(ticketType);
		trk.setCURRENT_STEP(status);
		trk.setACTIVITY_DATE(dateOnly);
		trk.setACTIVITY_DATE_TIME(nowStr);
		trk.setACTIVITY_NAME(actor);
		trk.setACTIVITY_COMPANY(nonEmptyOr(user.getCompany(), "Velox"));
		trk.setSTATUS(status);
		trk.setMESSAGE(message);
		trk.setTICKET_RAISED_NAME(raisedByName);
		trk.setTICKET_RAISED_BY_COMPANY(raisedByCompany);
		trk.setPRIORITY(priority);
		trk.setSEVERITY(severity);
		currentSession().save(trk);
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	private static void requireRequesterOrApprover(String requester, MobileUserClaims user, String resourceName) {
		if (isEFormAdminOrApprover(user)) {
			return;
		}
		if (!trim(user.getUsername()).equalsIgnoreCase(trim(requester))) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have access to this " + resourceName);
		}
	}

	private static Map<String, Object> toUserSoftwareMap(USER_SOFTWARE_MAP row) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", row.getSRNO());
		map.put("username", nonEmptyOr(row.getUSERNAME(), "NA"));
		map.put("productName", nonEmptyOr(row.getPRODUCT_NAME(), "NA"));
		map.put("projectId", nonEmptyOr(row.getPROJECT_ID(), "NA"));
		map.put("assetCode", nonEmptyOr(row.getASSET_CODE(), "NA"));
		map.put("appliedDate", nonEmptyOr(row.getAPPLIED_DATE(), ""));
		map.put("status", nonEmptyOr(row.getSTATUS(), "Active"));
		return map;
	}

	private static Map<String, Object> toSoftwareRequestMap(SOFTWARE_REQUEST sr) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", sr.getSRNO());
		map.put("ticketId", nonEmptyOr(sr.getT_ID(), "SWR-" + sr.getSRNO()));
		map.put("status", nonEmptyOr(sr.getSTATUS(), "NA"));
		map.put("requester", nonEmptyOr(sr.getT_REQUESTER(), "NA"));
		map.put("requesterFullname", nonEmptyOr(sr.getT_REQUESTER_FULLNAME(), "NA"));
		map.put("softwareName", nonEmptyOr(sr.getS_NAME(), "NA"));
		map.put("softwareCost", nonEmptyOr(sr.getS_COST(), "0"));
		map.put("category", nonEmptyOr(sr.getCATEGORY(), "Paid"));
		map.put("assetTag", nonEmptyOr(sr.getASSET_TAG(), "NA"));
		map.put("priority", nonEmptyOr(sr.getPRIORITY(), "Medium"));
		map.put("description", nonEmptyOr(sr.getT_DESC(), ""));
		map.put("raisedDate", nonEmptyOr(sr.getRAISED_DATE(), ""));
		map.put("complianceApprover", nonEmptyOr(sr.getIT_COMPIANCE_APPROVAL_NAME_FULLNAME(), ""));
		map.put("managerApprover", nonEmptyOr(sr.getAPPROVAR_NAME_FULLNAME(), ""));
		map.put("supportApprover", nonEmptyOr(sr.getRT_APPROVAL_FULLNAME(), ""));
		map.put("licenseKey", nonEmptyOr(sr.getLISENCE_KEY(), ""));
		return map;
	}

	private static Map<String, Object> toSoftwareReleaseMap(SOFTWARE_RELEASE rel) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", rel.getSRNO());
		map.put("ticketId", nonEmptyOr(rel.getT_ID(), "REL-" + rel.getSRNO()));
		map.put("status", nonEmptyOr(rel.getSTATUS(), "NA"));
		map.put("requester", nonEmptyOr(rel.getT_REQUESTER(), "NA"));
		map.put("requesterFullname", nonEmptyOr(rel.getT_REQUESTER_FULLNAME(), "NA"));
		map.put("softwareName", nonEmptyOr(rel.getS_NAME(), "NA"));
		map.put("assetCode", nonEmptyOr(rel.getASSET_CODE(), "NA"));
		map.put("requestCategory", nonEmptyOr(rel.getREQUEST_CATEGORY(), "Release"));
		map.put("description", nonEmptyOr(rel.getT_DESC(), ""));
		map.put("raisedDate", nonEmptyOr(rel.getRAISED_DATE(), ""));
		map.put("managerApprover", nonEmptyOr(rel.getAPPROVAR_NAME_FULLNAME(), ""));
		map.put("supportApprover", nonEmptyOr(rel.getRT_APPROVAL_FULLNAME(), ""));
		map.put("ntApprover", nonEmptyOr(rel.getNT_APPROVER_FULLNAME(), ""));
		map.put("mailApprover", nonEmptyOr(rel.getMAIL_APPROVER_FULLNAME(), ""));
		return map;
	}

	private static Map<String, Object> toSoftwareTransferMap(SOFTWARE_TRANSFER tr) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", tr.getSRNO());
		map.put("ticketId", nonEmptyOr(tr.getT_ID(), "TRF-" + tr.getSRNO()));
		map.put("status", nonEmptyOr(tr.getSTATUS(), "NA"));
		map.put("requester", nonEmptyOr(tr.getT_REQUESTER(), "NA"));
		map.put("requesterFullname", nonEmptyOr(tr.getT_REQUESTER_FULLNAME(), "NA"));
		map.put("toEmployee", nonEmptyOr(tr.getTO_EMPLOYEE(), "NA"));
		map.put("softwareName", nonEmptyOr(tr.getS_NAME(), "NA"));
		map.put("assetTag", nonEmptyOr(tr.getASSET_TAG(), "NA"));
		map.put("newAssetCode", nonEmptyOr(tr.getNEW_ASSET_CODE(), "NA"));
		map.put("description", nonEmptyOr(tr.getDESCRIPTION(), ""));
		map.put("raisedDate", nonEmptyOr(tr.getRAISED_DATE(), ""));
		map.put("managerApprover", nonEmptyOr(tr.getAPPROVAR_NAME_FULLNAME(), ""));
		map.put("secondManagerApprover", nonEmptyOr(tr.getTO_EMP_APPROVAR_NAME_FULLNAME(), ""));
		map.put("supportApprover", nonEmptyOr(tr.getRT_APPROVAL_FULLNAME(), ""));
		return map;
	}
}
