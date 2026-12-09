package com.velox.itsm.api;

import static com.velox.itsm.api.MobileAdminSupport.deletedId;
import static com.velox.itsm.api.MobileAdminSupport.nextId;
import static com.velox.itsm.api.MobileAdminSupport.optField;
import static com.velox.itsm.api.MobileAdminSupport.reqField;
import static com.velox.itsm.api.MobileAdminSupport.requireEntity;
import static com.velox.itsm.api.MobileApiResponses.nonEmptyOr;
import static com.velox.itsm.api.MobileApiResponses.trim;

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

import com.velox.itsm.model.AD_USER_MANAGE;
import com.velox.itsm.model.BUSINESS_ID_REQUEST;
import com.velox.itsm.model.EFORM_BUSINESS_REQUEST_ACTIVITYLOG;
import com.velox.itsm.model.EFORM_BUSINESS_REQUEST_TRACKING;
import com.velox.itsm.model.SMTP_REQUEST;
import com.velox.itsm.model.SMTP_REQUEST_ACTIVITYLOG;
import com.velox.itsm.model.SMTP_REQUEST_TRACKING;

/**
 * E-Form dashboard, AD user provisioning, Business ID requests, and SMTP relay requests.
 */
@Service
@Transactional
public class MobileEFormAccessService {

	private static final DateTimeFormatter DATE_TIME_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
	private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

	private final SessionFactory sessionFactory;

	public MobileEFormAccessService(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getDashboard(MobileUserClaims user) {
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		boolean elevated = isEFormAdminOrApprover(user);

		Map<String, Object> summary = new LinkedHashMap<>();
		summary.put("softwareRequests", count("SELECT count(SRNO) FROM SOFTWARE_REQUEST"));
		summary.put("softwareReleases", count("SELECT count(SRNO) FROM SOFTWARE_RELEASE"));
		summary.put("softwareTransfers", count("SELECT count(SRNO) FROM SOFTWARE_TRANSFER"));
		summary.put("businessIdRequests", count("SELECT count(SRNO) FROM BUSINESS_ID_REQUEST"));
		summary.put("smtpRequests", count("SELECT count(SRNO) FROM SMTP_REQUEST"));
		summary.put("adUsers", elevated ? count("SELECT count(SR_NO) FROM AD_USER_MANAGE") : 0L);

		Query mySw = currentSession().createQuery(
				"SELECT count(SRNO) FROM USER_SOFTWARE_MAP WHERE USERNAME = :uname");
		mySw.setParameter("uname", trim(user.getUsername()));
		summary.put("myMappedSoftware", safeLong(mySw.uniqueResult()));

		Query myReq = currentSession().createQuery(
				"SELECT count(SRNO) FROM SOFTWARE_REQUEST WHERE T_REQUESTER = :uname OR T_REQUESTER_FULLNAME = :actor");
		myReq.setParameter("uname", trim(user.getUsername()));
		myReq.setParameter("actor", actor);
		summary.put("mySoftwareRequests", safeLong(myReq.uniqueResult()));
		return summary;
	}

	// -----------------------------------------------------------------------
	// AD User Onboarding (AD_USER_MANAGE)
	// -----------------------------------------------------------------------

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listAdUsers(String company, MobileUserClaims user) {
		requireAdminOrSupport(user);
		StringBuilder hql = new StringBuilder("FROM AD_USER_MANAGE WHERE 1=1 ");
		if (!trim(company).isEmpty()) {
			hql.append("AND COMPANY = :company ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!trim(company).isEmpty()) {
			query.setParameter("company", trim(company));
		}
		List<AD_USER_MANAGE> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (AD_USER_MANAGE row : rows) {
			out.add(toAdUserMap(row));
		}
		return out;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getAdUser(int id, MobileUserClaims user) {
		requireAdminOrSupport(user);
		AD_USER_MANAGE row = requireEntity(currentSession(), AD_USER_MANAGE.class, id, "AD user record not found");
		return toAdUserMap(row);
	}

	public Map<String, Object> createAdUser(Map<String, Object> body, MobileUserClaims user) {
		requireAdminOrSupport(user);
		String username = reqField(body, "username");
		Query dup = currentSession().createQuery("FROM AD_USER_MANAGE WHERE USERNAME = :uname");
		dup.setParameter("uname", username);
		dup.setMaxResults(1);
		if (!dup.list().isEmpty()) {
			throw new MobileApiException(HttpStatus.CONFLICT, "duplicate_record",
					"AD user with this username already exists");
		}

		AD_USER_MANAGE entity = new AD_USER_MANAGE();
		entity.setSR_NO(nextId(currentSession(), "AD_USER_MANAGE", "SR_NO"));
		entity.setNAME(reqField(body, "name"));
		entity.setUSERNAME(username);
		entity.setEMAIL(reqField(body, "email"));
		entity.setCOMPANY(optField(body, "company", nonEmptyOr(user.getCompany(), "Velox")));
		entity.setUSERTYPE(optField(body, "userType", "User"));
		entity.setDEPT(optField(body, "department", "NA"));
		entity.setDOB(optField(body, "dob", ""));
		entity.setB_NAME(optField(body, "branch", nonEmptyOr(user.getBranch(), "NA")));
		entity.setPHONE_NO(optField(body, "phone", "NA"));
		entity.setDESIGNATION(optField(body, "designation", "NA"));
		entity.setPASSWORD("");
		entity.setCONFPASS("");
		currentSession().save(entity);
		return toAdUserMap(entity);
	}

	public Map<String, Object> deleteAdUser(int id, MobileUserClaims user) {
		requireAdminOrSupport(user);
		AD_USER_MANAGE row = requireEntity(currentSession(), AD_USER_MANAGE.class, id, "AD user record not found");
		currentSession().delete(row);
		return deletedId(id);
	}

	// -----------------------------------------------------------------------
	// Business ID Requests (BUSINESS_ID_REQUEST)
	// -----------------------------------------------------------------------

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listBusinessIdRequests(
			String scope, String statusFilter, MobileUserClaims user) {
		String normScope = trim(scope).toLowerCase(Locale.ROOT);
		String uname = trim(user.getUsername());
		boolean elevated = isEFormAdminOrApprover(user);

		StringBuilder hql = new StringBuilder("FROM BUSINESS_ID_REQUEST WHERE 1=1 ");
		if ("mine".equals(normScope) || (!elevated && normScope.isEmpty())) {
			hql.append("AND T_REQUESTER = :uname ");
		} else if ("manager-pending".equals(normScope)) {
			hql.append("AND STATUS = 'Pending For Managers Approval' ");
		} else if ("gal-pending".equals(normScope)) {
			hql.append("AND STATUS = 'Pending For GAL Update' ");
		} else if ("mail-pending".equals(normScope)) {
			hql.append("AND STATUS = 'Pending For Mail Admin' ");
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
		List<BUSINESS_ID_REQUEST> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (BUSINESS_ID_REQUEST row : rows) {
			out.add(toBusinessIdMap(row));
		}
		return out;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getBusinessIdRequest(int id, MobileUserClaims user) {
		BUSINESS_ID_REQUEST req = requireEntity(currentSession(), BUSINESS_ID_REQUEST.class, id,
				"Business ID request not found");
		requireBusinessAccess(req, user);
		Map<String, Object> map = toBusinessIdMap(req);

		String tId = nonEmptyOr(req.getT_ID(), "BIZ-" + id);
		Query logQ = currentSession().createQuery(
				"FROM EFORM_BUSINESS_REQUEST_ACTIVITYLOG WHERE T_ID = :tid ORDER BY SR_NO DESC");
		logQ.setParameter("tid", tId);
		List<EFORM_BUSINESS_REQUEST_ACTIVITYLOG> logs = logQ.list();
		List<Map<String, Object>> activityLog = new ArrayList<>(logs.size());
		for (EFORM_BUSINESS_REQUEST_ACTIVITYLOG l : logs) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("id", l.getSR_NO());
			item.put("status", nonEmptyOr(l.getSTATUS(), "NA"));
			item.put("changedBy", nonEmptyOr(l.getT_CHANGEBY(), "NA"));
			item.put("role", nonEmptyOr(l.getROLE_TYPE(), "NA"));
			item.put("dateTime", nonEmptyOr(l.getT_DATETIME(), ""));
			item.put("description", nonEmptyOr(l.getT_DESC(), ""));
			activityLog.add(item);
		}
		map.put("activityLog", activityLog);

		Query trkQ = currentSession().createQuery(
				"FROM EFORM_BUSINESS_REQUEST_TRACKING WHERE T_ID = :tid ORDER BY SR_NO DESC");
		trkQ.setParameter("tid", tId);
		List<EFORM_BUSINESS_REQUEST_TRACKING> tracks = trkQ.list();
		List<Map<String, Object>> tracking = new ArrayList<>(tracks.size());
		for (EFORM_BUSINESS_REQUEST_TRACKING t : tracks) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("id", t.getSR_NO());
			item.put("status", nonEmptyOr(t.getSTATUS(), "NA"));
			item.put("actor", nonEmptyOr(t.getACTIVITY_NAME(), "NA"));
			item.put("dateTime", nonEmptyOr(t.getACTIVITY_DATE_TIME(), ""));
			item.put("message", nonEmptyOr(t.getMESSAGE(), ""));
			tracking.add(item);
		}
		map.put("tracking", tracking);
		return map;
	}

	public Map<String, Object> createBusinessIdRequest(Map<String, Object> body, MobileUserClaims user) {
		int srno = nextId(currentSession(), "BUSINESS_ID_REQUEST", "SRNO");
		String tId = optField(body, "ticketId", "BIZ-" + srno);
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		BUSINESS_ID_REQUEST entity = new BUSINESS_ID_REQUEST();
		entity.setSRNO(srno);
		entity.setT_ID(tId);
		entity.setP_ID(optField(body, "pid", tId));
		entity.setSTATUS("Pending For Managers Approval");
		entity.setRAISED_DATE(nowStr);
		entity.setT_REQUESTER(nonEmptyOr(user.getUsername(), actor));
		entity.setT_REQUESTER_FULLNAME(actor);
		entity.setT_COMPANY(nonEmptyOr(user.getCompany(), optField(body, "company", "Velox")));
		entity.setT_BRANCH(nonEmptyOr(user.getBranch(), optField(body, "branch", "NA")));
		entity.setT_DEPARTMENT(nonEmptyOr(user.getDepartment(), optField(body, "department", "NA")));
		entity.setT_PHONE(optField(body, "phone", "NA"));
		entity.setEMAIL_ID(optField(body, "email", "NA"));
		entity.setBUSINESS_TYPE_ID(reqField(body, "businessTypeId"));
		entity.setBUSINESS_TYPE_ID_NAME(reqField(body, "businessIdName"));
		entity.setDOMAIN(optField(body, "domain", "velox.co.in"));
		entity.setREQUEST_TYPE(optField(body, "requestType", "Permanent"));
		entity.setTEMP_DATE(optField(body, "tempDate", ""));
		entity.setGROUPNAME(optField(body, "groupName", "NA"));
		entity.setPRIORITY(optField(body, "priority", "Medium"));
		entity.setSEVERITY(optField(body, "severity", "Medium"));
		entity.setT_DESC(reqField(body, "description"));
		entity.setDESCRIPTION(entity.getT_DESC());
		currentSession().save(entity);

		appendBusinessAudit(entity, user, "Pending For Managers Approval", "Business ID request submitted");
		return toBusinessIdMap(entity);
	}

	public Map<String, Object> managerReviewBusinessId(int id, Map<String, Object> body, MobileUserClaims user) {
		requireApprover(user);
		BUSINESS_ID_REQUEST entity = requireEntity(currentSession(), BUSINESS_ID_REQUEST.class, id,
				"Business ID request not found");
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String note = optField(body, "note", "");

		entity.setAPPROVAR_NAME(user.getUsername());
		entity.setAPPROVAR_NAME_FULLNAME(actor);
		entity.setAPPROVAR_DATE(nowStr);
		entity.setAPPROVAL_NOTE(note);

		if ("approve".equals(decision)) {
			String nextStatus = "Permanent".equalsIgnoreCase(trim(entity.getREQUEST_TYPE()))
					? "Pending For GAL Update"
					: "Pending For Mail Admin";
			entity.setSTATUS(optField(body, "nextStatus", nextStatus));
			appendBusinessAudit(entity, user, entity.getSTATUS(), note.isEmpty() ? "Approved by Manager" : note);
		} else if ("reject".equals(decision)) {
			String reason = reqField(body, "reason");
			entity.setSTATUS("Rejected By Manager");
			entity.setAPPROVAL_DESCRIPTION(reason);
			appendBusinessAudit(entity, user, entity.getSTATUS(), reason);
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(entity);
		return toBusinessIdMap(entity);
	}

	public Map<String, Object> galReviewBusinessId(int id, Map<String, Object> body, MobileUserClaims user) {
		requireApprover(user);
		BUSINESS_ID_REQUEST entity = requireEntity(currentSession(), BUSINESS_ID_REQUEST.class, id,
				"Business ID request not found");
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String note = optField(body, "note", "");

		entity.setGALUPDATE_USERNAME(user.getUsername());
		entity.setGALUPDATE_FULLNAME(actor);
		entity.setGALUPDATE_APPROVAL_DATE(nowStr);
		entity.setGALUPDATE_NOTE(note);

		if ("approve".equals(decision)) {
			entity.setSTATUS("Pending For Mail Admin");
			appendBusinessAudit(entity, user, entity.getSTATUS(), note.isEmpty() ? "GAL updated" : note);
		} else if ("reject".equals(decision)) {
			String reason = reqField(body, "reason");
			entity.setSTATUS("Rejected By GAL Team");
			entity.setGALUPDATE_NOTE(reason);
			appendBusinessAudit(entity, user, entity.getSTATUS(), reason);
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(entity);
		return toBusinessIdMap(entity);
	}

	public Map<String, Object> mailAdminReviewBusinessId(int id, Map<String, Object> body, MobileUserClaims user) {
		requireApprover(user);
		BUSINESS_ID_REQUEST entity = requireEntity(currentSession(), BUSINESS_ID_REQUEST.class, id,
				"Business ID request not found");
		String decision = optField(body, "decision", "resolve").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String note = optField(body, "note", "");

		entity.setML_APPROVAR_USERLNAME(user.getUsername());
		entity.setML_APPROVAR_FULLNAME(actor);
		entity.setML_APPROVAR_DATE(nowStr);
		entity.setML_APPROVAR_NOTE(note);

		if ("approve".equals(decision) || "resolve".equals(decision)) {
			entity.setSTATUS(optField(body, "status", "Resolved"));
			appendBusinessAudit(entity, user, entity.getSTATUS(), note.isEmpty() ? "Resolved by Mail Admin" : note);
		} else if ("reject".equals(decision)) {
			String reason = reqField(body, "reason");
			entity.setSTATUS("Rejected By Mail Admin");
			entity.setML_APPROVAR_NOTE(reason);
			appendBusinessAudit(entity, user, entity.getSTATUS(), reason);
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve', 'resolve', or 'reject'");
		}
		currentSession().update(entity);
		return toBusinessIdMap(entity);
	}

	public Map<String, Object> closeBusinessIdRequest(int id, Map<String, Object> body, MobileUserClaims user) {
		BUSINESS_ID_REQUEST entity = requireEntity(currentSession(), BUSINESS_ID_REQUEST.class, id,
				"Business ID request not found");
		requireBusinessAccess(entity, user);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String note = optField(body, "note", "Closed by requester");

		entity.setSTATUS("Closed");
		entity.setCLOSED_BY(user.getUsername());
		entity.setCLOSED_BY_FULLNAME(actor);
		entity.setCLOSED_DATE(LocalDateTime.now().format(DATE_TIME_FMT));
		currentSession().update(entity);

		appendBusinessAudit(entity, user, "Closed", note);
		return toBusinessIdMap(entity);
	}

	public Map<String, Object> reopenBusinessIdRequest(int id, Map<String, Object> body, MobileUserClaims user) {
		BUSINESS_ID_REQUEST entity = requireEntity(currentSession(), BUSINESS_ID_REQUEST.class, id,
				"Business ID request not found");
		requireBusinessAccess(entity, user);
		String reason = reqField(body, "reason");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		entity.setSTATUS("Re-Opened");
		entity.setRE_OPENED_BY(user.getUsername());
		entity.setRE_OPENED_BY_FULLNAME(actor);
		entity.setRE_OPENED_DATE(LocalDateTime.now().format(DATE_TIME_FMT));
		currentSession().update(entity);

		appendBusinessAudit(entity, user, "Re-Opened", reason);
		return toBusinessIdMap(entity);
	}

	// -----------------------------------------------------------------------
	// SMTP Requests (SMTP_REQUEST)
	// -----------------------------------------------------------------------

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listSmtpRequests(
			String scope, String statusFilter, MobileUserClaims user) {
		String normScope = trim(scope).toLowerCase(Locale.ROOT);
		String uname = trim(user.getUsername());
		boolean elevated = isEFormAdminOrApprover(user);

		StringBuilder hql = new StringBuilder("FROM SMTP_REQUEST WHERE 1=1 ");
		if ("mine".equals(normScope) || (!elevated && normScope.isEmpty())) {
			hql.append("AND T_REQUESTER = :uname ");
		} else if ("manager-pending".equals(normScope)) {
			hql.append("AND STATUS = 'Pending For Managers Approval' ");
		} else if ("mail-pending".equals(normScope)) {
			hql.append("AND STATUS = 'Pending For Mail Admin' ");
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
		List<SMTP_REQUEST> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (SMTP_REQUEST row : rows) {
			out.add(toSmtpMap(row));
		}
		return out;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getSmtpRequest(int id, MobileUserClaims user) {
		SMTP_REQUEST req = requireEntity(currentSession(), SMTP_REQUEST.class, id, "SMTP request not found");
		requireSmtpAccess(req, user);
		Map<String, Object> map = toSmtpMap(req);

		String tId = nonEmptyOr(req.getT_ID(), "SMTP-" + id);
		Query logQ = currentSession().createQuery(
				"FROM SMTP_REQUEST_ACTIVITYLOG WHERE T_ID = :tid ORDER BY SR_NO DESC");
		logQ.setParameter("tid", tId);
		List<SMTP_REQUEST_ACTIVITYLOG> logs = logQ.list();
		List<Map<String, Object>> activityLog = new ArrayList<>(logs.size());
		for (SMTP_REQUEST_ACTIVITYLOG l : logs) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("id", l.getSR_NO());
			item.put("status", nonEmptyOr(l.getSTATUS(), "NA"));
			item.put("changedBy", nonEmptyOr(l.getT_CHANGEBY(), "NA"));
			item.put("role", nonEmptyOr(l.getROLE_TYPE(), "NA"));
			item.put("dateTime", nonEmptyOr(l.getT_DATETIME(), ""));
			item.put("description", nonEmptyOr(l.getT_DESC(), ""));
			activityLog.add(item);
		}
		map.put("activityLog", activityLog);

		Query trkQ = currentSession().createQuery(
				"FROM SMTP_REQUEST_TRACKING WHERE T_ID = :tid ORDER BY SR_NO DESC");
		trkQ.setParameter("tid", tId);
		List<SMTP_REQUEST_TRACKING> tracks = trkQ.list();
		List<Map<String, Object>> tracking = new ArrayList<>(tracks.size());
		for (SMTP_REQUEST_TRACKING t : tracks) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("id", t.getSR_NO());
			item.put("status", nonEmptyOr(t.getSTATUS(), "NA"));
			item.put("actor", nonEmptyOr(t.getACTIVITY_NAME(), "NA"));
			item.put("dateTime", nonEmptyOr(t.getACTIVITY_DATE_TIME(), ""));
			item.put("message", nonEmptyOr(t.getMESSAGE(), ""));
			tracking.add(item);
		}
		map.put("tracking", tracking);
		return map;
	}

	public Map<String, Object> createSmtpRequest(Map<String, Object> body, MobileUserClaims user) {
		int srno = nextId(currentSession(), "SMTP_REQUEST", "SRNO");
		String tId = optField(body, "ticketId", "SMTP-" + srno);
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		SMTP_REQUEST entity = new SMTP_REQUEST();
		entity.setSRNO(srno);
		entity.setT_ID(tId);
		entity.setP_ID(optField(body, "pid", tId));
		entity.setSTATUS("Pending For Managers Approval");
		entity.setRAISED_DATE(nowStr);
		entity.setT_REQUESTER(nonEmptyOr(user.getUsername(), actor));
		entity.setT_REQUESTER_FULLNAME(actor);
		entity.setT_COMPANY(nonEmptyOr(user.getCompany(), optField(body, "company", "Velox")));
		entity.setT_BRANCH(nonEmptyOr(user.getBranch(), optField(body, "branch", "NA")));
		entity.setT_DEPARTMENT(nonEmptyOr(user.getDepartment(), optField(body, "department", "NA")));
		entity.setT_PHONE(optField(body, "phone", "NA"));
		entity.setEMAIL_ID(optField(body, "email", "NA"));
		entity.setAPPLICATION_SERVER(reqField(body, "applicationServer"));
		entity.setAPPLICATION_SERVER_IP(reqField(body, "applicationServerIp"));
		entity.setSERVER_LOCATION_CODE(optField(body, "serverLocationCode", "NA"));
		entity.setSERVER_LOCATION_CITY(optField(body, "serverLocationCity", "NA"));
		entity.setMAIL_CHECK(optField(body, "mailCheck", "Internal"));
		entity.setMAILS_PER_DAY(optField(body, "mailsPerDay", "100"));
		entity.setMAIL_SIZE(optField(body, "mailSize", "5MB"));
		entity.setEXPIRY_DATE(optField(body, "expiryDate", ""));
		entity.setPRIORITY(optField(body, "priority", "Medium"));
		entity.setSEVERITY(optField(body, "severity", "Medium"));
		entity.setDESCRIPTION(reqField(body, "description"));
		currentSession().save(entity);

		appendSmtpAudit(entity, user, "Pending For Managers Approval", "SMTP request submitted");
		return toSmtpMap(entity);
	}

	public Map<String, Object> managerReviewSmtp(int id, Map<String, Object> body, MobileUserClaims user) {
		requireApprover(user);
		SMTP_REQUEST entity = requireEntity(currentSession(), SMTP_REQUEST.class, id, "SMTP request not found");
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String note = optField(body, "note", "");

		entity.setAPPROVAR_NAME(user.getUsername());
		entity.setAPPROVAR_NAME_FULLNAME(actor);
		entity.setAPPROVAR_DATE(nowStr);
		entity.setAPPROVAL_NOTE(note);

		if ("approve".equals(decision)) {
			entity.setSTATUS("Pending For Mail Admin");
			appendSmtpAudit(entity, user, entity.getSTATUS(), note.isEmpty() ? "Approved by Manager" : note);
		} else if ("reject".equals(decision)) {
			String reason = reqField(body, "reason");
			entity.setSTATUS("Rejected By Manager");
			entity.setAPPROVAL_NOTE(reason);
			appendSmtpAudit(entity, user, entity.getSTATUS(), reason);
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(entity);
		return toSmtpMap(entity);
	}

	public Map<String, Object> mailAdminReviewSmtp(int id, Map<String, Object> body, MobileUserClaims user) {
		requireApprover(user);
		SMTP_REQUEST entity = requireEntity(currentSession(), SMTP_REQUEST.class, id, "SMTP request not found");
		String decision = optField(body, "decision", "resolve").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String note = optField(body, "note", "");

		entity.setML_APPROVAR(user.getUsername());
		entity.setML_APPROVAR_FULLNAME(actor);
		entity.setML_APPROVAR_DATE(nowStr);
		entity.setML_APPROVAR_NOTE(note);

		if ("approve".equals(decision) || "resolve".equals(decision)) {
			entity.setSTATUS(optField(body, "status", "Resolved"));
			appendSmtpAudit(entity, user, entity.getSTATUS(), note.isEmpty() ? "Resolved by Mail Admin" : note);
		} else if ("reject".equals(decision)) {
			String reason = reqField(body, "reason");
			entity.setSTATUS("Rejected By Mail Admin");
			entity.setML_APPROVAR_NOTE(reason);
			appendSmtpAudit(entity, user, entity.getSTATUS(), reason);
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve', 'resolve', or 'reject'");
		}
		currentSession().update(entity);
		return toSmtpMap(entity);
	}

	public Map<String, Object> closeSmtpRequest(int id, Map<String, Object> body, MobileUserClaims user) {
		SMTP_REQUEST entity = requireEntity(currentSession(), SMTP_REQUEST.class, id, "SMTP request not found");
		requireSmtpAccess(entity, user);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String reason = optField(body, "reason", "Closed by requester");

		entity.setSTATUS("Closed");
		entity.setCLOSED_BY(user.getUsername());
		entity.setCLOSED_BY_FULLNAME(actor);
		entity.setCLOSED_DATE(LocalDateTime.now().format(DATE_TIME_FMT));
		entity.setCLOSED_REASON(reason);
		currentSession().update(entity);

		appendSmtpAudit(entity, user, "Closed", reason);
		return toSmtpMap(entity);
	}

	public Map<String, Object> reopenSmtpRequest(int id, Map<String, Object> body, MobileUserClaims user) {
		SMTP_REQUEST entity = requireEntity(currentSession(), SMTP_REQUEST.class, id, "SMTP request not found");
		requireSmtpAccess(entity, user);
		String reason = reqField(body, "reason");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		entity.setSTATUS("Re-Opened");
		entity.setRE_OPENED_BY(user.getUsername());
		entity.setRE_OPENED_BY_FULLNAME(actor);
		entity.setRE_OPENED_DATE(LocalDateTime.now().format(DATE_TIME_FMT));
		entity.setRE_OPENED_REASON(reason);
		currentSession().update(entity);

		appendSmtpAudit(entity, user, "Re-Opened", reason);
		return toSmtpMap(entity);
	}

	// -----------------------------------------------------------------------
	// Helpers & Audit Logs
	// -----------------------------------------------------------------------

	private void appendBusinessAudit(
			BUSINESS_ID_REQUEST req, MobileUserClaims user, String status, String message) {
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String dateOnly = LocalDate.now().format(DATE_FMT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		EFORM_BUSINESS_REQUEST_ACTIVITYLOG log = new EFORM_BUSINESS_REQUEST_ACTIVITYLOG();
		log.setSR_NO(nextId(currentSession(), "EFORM_BUSINESS_REQUEST_ACTIVITYLOG", "SR_NO"));
		log.setT_ID(req.getT_ID());
		log.setSTATUS(status);
		log.setT_DATETIME(nowStr);
		log.setT_CHANGEBY(actor);
		log.setROLE_TYPE(nonEmptyOr(user.getRole(), "User"));
		log.setT_DESC(message);
		log.setT_COMPANY(nonEmptyOr(user.getCompany(), "Velox"));
		log.setT_FULLNAME(actor);
		log.setPRIORITY(req.getPRIORITY());
		log.setSEVERITY(req.getSEVERITY());
		log.setTICKET_TYPE("BusinessId");
		currentSession().save(log);

		EFORM_BUSINESS_REQUEST_TRACKING trk = new EFORM_BUSINESS_REQUEST_TRACKING();
		trk.setSR_NO(nextId(currentSession(), "EFORM_BUSINESS_REQUEST_TRACKING", "SR_NO"));
		trk.setT_ID(req.getT_ID());
		trk.setACTIVITY_DATE(dateOnly);
		trk.setACTIVITY_DATE_TIME(nowStr);
		trk.setACTIVITY_NAME(actor);
		trk.setACTIVITY_COMPANY(nonEmptyOr(user.getCompany(), "Velox"));
		trk.setSTATUS(status);
		trk.setMESSAGE(message);
		trk.setTICKET_RAISED_NAME(req.getT_REQUESTER_FULLNAME());
		trk.setTICKET_RAISED_BY_COMPANY(req.getT_COMPANY());
		trk.setPRIORITY(req.getPRIORITY());
		trk.setSEVERITY(req.getSEVERITY());
		trk.setTICKET_TYPE("BusinessId");
		currentSession().save(trk);
	}

	private void appendSmtpAudit(SMTP_REQUEST req, MobileUserClaims user, String status, String message) {
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String dateOnly = LocalDate.now().format(DATE_FMT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		SMTP_REQUEST_ACTIVITYLOG log = new SMTP_REQUEST_ACTIVITYLOG();
		log.setSR_NO(nextId(currentSession(), "SMTP_REQUEST_ACTIVITYLOG", "SR_NO"));
		log.setT_ID(req.getT_ID());
		log.setSTATUS(status);
		log.setT_DATETIME(nowStr);
		log.setT_CHANGEBY(actor);
		log.setROLE_TYPE(nonEmptyOr(user.getRole(), "User"));
		log.setT_DESC(message);
		log.setT_COMPANY(nonEmptyOr(user.getCompany(), "Velox"));
		log.setT_FULLNAME(actor);
		log.setPRIORITY(req.getPRIORITY());
		log.setSEVERITY(req.getSEVERITY());
		currentSession().save(log);

		SMTP_REQUEST_TRACKING trk = new SMTP_REQUEST_TRACKING();
		trk.setSR_NO(nextId(currentSession(), "SMTP_REQUEST_TRACKING", "SR_NO"));
		trk.setT_ID(req.getT_ID());
		trk.setACTIVITY_DATE(dateOnly);
		trk.setACTIVITY_DATE_TIME(nowStr);
		trk.setACTIVITY_NAME(actor);
		trk.setACTIVITY_COMPANY(nonEmptyOr(user.getCompany(), "Velox"));
		trk.setSTATUS(status);
		trk.setMESSAGE(message);
		trk.setTICKET_RAISED_NAME(req.getT_REQUESTER_FULLNAME());
		trk.setTICKET_RAISED_BY_COMPANY(req.getT_COMPANY());
		trk.setPRIORITY(req.getPRIORITY());
		trk.setSEVERITY(req.getSEVERITY());
		currentSession().save(trk);
	}

	private long count(String hql) {
		return safeLong(currentSession().createQuery(hql).uniqueResult());
	}

	private static long safeLong(Object val) {
		return val instanceof Number ? ((Number) val).longValue() : 0L;
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	static boolean isEFormAdminOrApprover(MobileUserClaims user) {
		String role = trim(user.getRole());
		return "Admin".equalsIgnoreCase(role)
				|| "MD".equalsIgnoreCase(role)
				|| "IT_Head".equalsIgnoreCase(role)
				|| "Support".equalsIgnoreCase(role)
				|| "Support_Manager".equalsIgnoreCase(role)
				|| "Remote_Support".equalsIgnoreCase(role)
				|| "Mail_Admin".equalsIgnoreCase(role)
				|| "IT_Compliance".equalsIgnoreCase(role)
				|| "Manager".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role);
	}

	private static void requireAdminOrSupport(MobileUserClaims user) {
		String role = trim(user.getRole());
		boolean allowed = "Admin".equalsIgnoreCase(role)
				|| "IT_Head".equalsIgnoreCase(role)
				|| "Support".equalsIgnoreCase(role)
				|| "Support_Manager".equalsIgnoreCase(role)
				|| "Remote_Support".equalsIgnoreCase(role);
		if (!allowed) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Admin or Support role required for AD provisioning");
		}
	}

	static void requireApprover(MobileUserClaims user) {
		if (!isEFormAdminOrApprover(user)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Your role is not authorized to review E-Form requests");
		}
	}

	private static void requireBusinessAccess(BUSINESS_ID_REQUEST req, MobileUserClaims user) {
		if (isEFormAdminOrApprover(user)) {
			return;
		}
		if (!trim(user.getUsername()).equalsIgnoreCase(trim(req.getT_REQUESTER()))) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have access to this Business ID request");
		}
	}

	private static void requireSmtpAccess(SMTP_REQUEST req, MobileUserClaims user) {
		if (isEFormAdminOrApprover(user)) {
			return;
		}
		if (!trim(user.getUsername()).equalsIgnoreCase(trim(req.getT_REQUESTER()))) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have access to this SMTP request");
		}
	}

	private static Map<String, Object> toAdUserMap(AD_USER_MANAGE row) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", row.getSR_NO());
		map.put("name", nonEmptyOr(row.getNAME(), "NA"));
		map.put("username", nonEmptyOr(row.getUSERNAME(), "NA"));
		map.put("email", nonEmptyOr(row.getEMAIL(), "NA"));
		map.put("company", nonEmptyOr(row.getCOMPANY(), "NA"));
		map.put("userType", nonEmptyOr(row.getUSERTYPE(), "User"));
		map.put("department", nonEmptyOr(row.getDEPT(), "NA"));
		map.put("branch", nonEmptyOr(row.getB_NAME(), "NA"));
		map.put("phone", nonEmptyOr(row.getPHONE_NO(), "NA"));
		map.put("designation", nonEmptyOr(row.getDESIGNATION(), "NA"));
		return map;
	}

	private static Map<String, Object> toBusinessIdMap(BUSINESS_ID_REQUEST req) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", req.getSRNO());
		map.put("ticketId", nonEmptyOr(req.getT_ID(), "BIZ-" + req.getSRNO()));
		map.put("status", nonEmptyOr(req.getSTATUS(), "NA"));
		map.put("requester", nonEmptyOr(req.getT_REQUESTER(), "NA"));
		map.put("requesterFullname", nonEmptyOr(req.getT_REQUESTER_FULLNAME(), "NA"));
		map.put("company", nonEmptyOr(req.getT_COMPANY(), "NA"));
		map.put("department", nonEmptyOr(req.getT_DEPARTMENT(), "NA"));
		map.put("businessTypeId", nonEmptyOr(req.getBUSINESS_TYPE_ID(), "NA"));
		map.put("businessIdName", nonEmptyOr(req.getBUSINESS_TYPE_ID_NAME(), "NA"));
		map.put("domain", nonEmptyOr(req.getDOMAIN(), "NA"));
		map.put("requestType", nonEmptyOr(req.getREQUEST_TYPE(), "Permanent"));
		map.put("tempDate", nonEmptyOr(req.getTEMP_DATE(), ""));
		map.put("priority", nonEmptyOr(req.getPRIORITY(), "Medium"));
		map.put("description", nonEmptyOr(req.getDESCRIPTION(), req.getT_DESC() == null ? "" : req.getT_DESC()));
		map.put("raisedDate", nonEmptyOr(req.getRAISED_DATE(), ""));
		map.put("approverName", nonEmptyOr(req.getAPPROVAR_NAME_FULLNAME(), ""));
		map.put("galApprover", nonEmptyOr(req.getGALUPDATE_FULLNAME(), ""));
		map.put("mailApprover", nonEmptyOr(req.getML_APPROVAR_FULLNAME(), ""));
		return map;
	}

	private static Map<String, Object> toSmtpMap(SMTP_REQUEST req) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", req.getSRNO());
		map.put("ticketId", nonEmptyOr(req.getT_ID(), "SMTP-" + req.getSRNO()));
		map.put("status", nonEmptyOr(req.getSTATUS(), "NA"));
		map.put("requester", nonEmptyOr(req.getT_REQUESTER(), "NA"));
		map.put("requesterFullname", nonEmptyOr(req.getT_REQUESTER_FULLNAME(), "NA"));
		map.put("company", nonEmptyOr(req.getT_COMPANY(), "NA"));
		map.put("applicationServer", nonEmptyOr(req.getAPPLICATION_SERVER(), "NA"));
		map.put("applicationServerIp", nonEmptyOr(req.getAPPLICATION_SERVER_IP(), "NA"));
		map.put("mailCheck", nonEmptyOr(req.getMAIL_CHECK(), "Internal"));
		map.put("mailsPerDay", nonEmptyOr(req.getMAILS_PER_DAY(), "100"));
		map.put("mailSize", nonEmptyOr(req.getMAIL_SIZE(), "5MB"));
		map.put("expiryDate", nonEmptyOr(req.getEXPIRY_DATE(), ""));
		map.put("description", nonEmptyOr(req.getDESCRIPTION(), ""));
		map.put("raisedDate", nonEmptyOr(req.getRAISED_DATE(), ""));
		map.put("approverName", nonEmptyOr(req.getAPPROVAR_NAME_FULLNAME(), ""));
		map.put("mailApprover", nonEmptyOr(req.getML_APPROVAR_FULLNAME(), ""));
		return map;
	}
}
