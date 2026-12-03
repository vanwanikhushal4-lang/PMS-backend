package com.velox.itsm.api;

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

import com.velox.itsm.model.ProjectKickOfMeeting;
import com.velox.itsm.model.UnderstandingDoc;
import com.velox.itsm.model.requirementDocument;

/**
 * Queries and updates Requirement Documents, Understanding Documents, and Kickoff Meetings in scm7.
 */
@Service
@Transactional
public class MobileDocumentService {

	private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

	private final SessionFactory sessionFactory;

	public MobileDocumentService(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listRequirements(String statusFilter, MobileUserClaims user) {
		String filter = trimOrEmpty(statusFilter);
		StringBuilder hql = new StringBuilder("FROM requirementDocument ");
		if (!filter.isEmpty()) {
			hql.append("WHERE RDStatus = :status ");
		}
		hql.append("ORDER BY SR_NO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (!filter.isEmpty()) {
			query.setParameter("status", filter);
		}
		List<requirementDocument> rows = query.list();
		List<Map<String, Object>> list = new ArrayList<>(rows.size());
		for (requirementDocument rd : rows) {
			list.add(toRequirementMap(rd));
		}
		return list;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getRequirement(int id) {
		requirementDocument rd = currentSession().get(requirementDocument.class, id);
		if (rd == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "document_not_found",
					"Requirement document not found");
		}
		return toRequirementMap(rd);
	}

	public Map<String, Object> reviewRequirement(
			int id, MobileDocumentReviewRequest req, MobileUserClaims user) {
		requireDocReviewer(user, true);
		requirementDocument rd = currentSession().get(requirementDocument.class, id);
		if (rd == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "document_not_found",
					"Requirement document not found");
		}
		String currentStatus = trimOrEmpty(rd.getRDStatus());
		if (!"RD Pending For Approval".equalsIgnoreCase(currentStatus)) {
			throw new MobileApiException(HttpStatus.CONFLICT, "invalid_document_state",
					"Requirement document is not pending approval");
		}
		String decision = parseDecision(req);
		if ("approve".equals(decision)) {
			rd.setRDStatus("RD Approved");
		} else {
			String reason = requireRejectReason(req);
			rd.setRDStatus("RD Rejected");
			rd.setRdNote(reason);
		}
		currentSession().update(rd);
		return toRequirementMap(rd);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listUnderstandings(String statusFilter, MobileUserClaims user) {
		String filter = trimOrEmpty(statusFilter);
		StringBuilder hql = new StringBuilder("FROM UnderstandingDoc ");
		if (!filter.isEmpty()) {
			hql.append("WHERE UDStatus = :status ");
		}
		hql.append("ORDER BY SR_NO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (!filter.isEmpty()) {
			query.setParameter("status", filter);
		}
		List<UnderstandingDoc> rows = query.list();
		List<Map<String, Object>> list = new ArrayList<>(rows.size());
		for (UnderstandingDoc ud : rows) {
			list.add(toUnderstandingMap(ud));
		}
		return list;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getUnderstanding(int id) {
		UnderstandingDoc ud = currentSession().get(UnderstandingDoc.class, id);
		if (ud == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "document_not_found",
					"Understanding document not found");
		}
		return toUnderstandingMap(ud);
	}

	public Map<String, Object> reviewUnderstanding(
			int id, MobileDocumentReviewRequest req, MobileUserClaims user) {
		requireDocReviewer(user, false);
		UnderstandingDoc ud = currentSession().get(UnderstandingDoc.class, id);
		if (ud == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "document_not_found",
					"Understanding document not found");
		}
		String currentStatus = trimOrEmpty(ud.getUDStatus());
		if (!"UD Pending For Approval".equalsIgnoreCase(currentStatus)) {
			throw new MobileApiException(HttpStatus.CONFLICT, "invalid_document_state",
					"Understanding document is not pending approval");
		}
		String decision = parseDecision(req);
		if ("approve".equals(decision)) {
			ud.setUDStatus("UD Approved By MD");
		} else {
			String reason = requireRejectReason(req);
			ud.setUDStatus("UD Rejected By MD");
			ud.setRejectMDReason(reason);
			ud.setRejectedByMD(user.getUsername());
			ud.setRejectedMDDate(LocalDate.now().format(DATE_FORMAT));
		}
		currentSession().update(ud);
		return toUnderstandingMap(ud);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listKickoffs(String statusFilter) {
		String filter = trimOrEmpty(statusFilter);
		StringBuilder hql = new StringBuilder("FROM ProjectKickOfMeeting ");
		if (!filter.isEmpty()) {
			hql.append("WHERE Status = :status ");
		}
		hql.append("ORDER BY SR_NO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (!filter.isEmpty()) {
			query.setParameter("status", filter);
		}
		List<ProjectKickOfMeeting> rows = query.list();
		List<Map<String, Object>> list = new ArrayList<>(rows.size());
		for (ProjectKickOfMeeting kom : rows) {
			list.add(toKickoffMap(kom));
		}
		return list;
	}

	public Map<String, Object> scheduleKickoff(MobileKickoffRequest req, MobileUserClaims user) {
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"Kickoff payload is required");
		}
		String date = trimOrEmpty(req.getDate());
		String poNumber = trimOrEmpty(req.getPoNumber());
		String udNumber = trimOrEmpty(req.getUdNumber());
		String typesMeeting = trimOrEmpty(req.getTypesMeeting());

		if (date.isEmpty() || poNumber.isEmpty() || typesMeeting.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"date, poNumber, and typesMeeting are required");
		}

		Integer maxSrNo = (Integer) currentSession()
				.createQuery("SELECT MAX(SR_NO) FROM ProjectKickOfMeeting")
				.uniqueResult();
		int nextSrNo = maxSrNo == null ? 1 : maxSrNo + 1;

		ProjectKickOfMeeting kom = new ProjectKickOfMeeting();
		kom.setSR_NO(nextSrNo);
		kom.setProjectHead(nonEmptyOrDefault(req.getProjectHead(), user.getFullname()));
		kom.setSalesManager(nonEmptyOrDefault(req.getSalesManager(), "NA"));
		kom.setProductionManager(nonEmptyOrDefault(req.getProductionManager(), "NA"));
		kom.setDate(date);
		kom.setTypesMeeting(typesMeeting);
		kom.setTypesOfRooms(nonEmptyOrDefault(req.getTypesOfRooms(), "NA"));
		kom.setRoomCapacity(nonEmptyOrDefault(req.getRoomCapacity(), "NA"));
		kom.setPersonInMetting(nonEmptyOrDefault(req.getPersonInMeeting(), "NA"));
		kom.setPo_Number(poNumber);
		kom.setUD_number(udNumber.isEmpty() ? "NA" : udNumber);
		kom.setGeneratedLink(nonEmptyOrDefault(req.getGeneratedLink(), ""));
		kom.setStatus("Scheduled");
		currentSession().save(kom);
		return toKickoffMap(kom);
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	private static void requireDocReviewer(MobileUserClaims user, boolean requirementOnly) {
		String role = trimOrEmpty(user.getRole());
		boolean allowed = "MD".equalsIgnoreCase(role)
				|| "Admin".equalsIgnoreCase(role)
				|| (!requirementOnly && "Head_Projects".equalsIgnoreCase(role));
		if (!allowed) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Your role is not authorized to review this document");
		}
	}

	private static String parseDecision(MobileDocumentReviewRequest req) {
		if (req == null || trimOrEmpty(req.getDecision()).isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision ('approve' or 'reject') is required");
		}
		String d = req.getDecision().trim().toLowerCase(Locale.ROOT);
		if (!"approve".equals(d) && !"reject".equals(d)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		return d;
	}

	private static String requireRejectReason(MobileDocumentReviewRequest req) {
		String reason = req == null ? "" : trimOrEmpty(req.getReason());
		if (reason.isEmpty() || reason.length() > 255) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"reason is required (1-255 characters) when rejecting");
		}
		return reason;
	}

	private static Map<String, Object> toRequirementMap(requirementDocument rd) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", rd.getSR_NO());
		map.put("rdId", nonEmptyOrDefault(rd.getRd_id(), "RD-" + rd.getSR_NO()));
		map.put("poNumber", nonEmptyOrDefault(rd.getPOnumber(), "NA"));
		map.put("functionName", nonEmptyOrDefault(rd.getFunctionName(), "NA"));
		map.put("productSuit", nonEmptyOrDefault(rd.getProductSuitName(), "NA"));
		map.put("securityTool", nonEmptyOrDefault(rd.getSecurityTool(), "NA"));
		map.put("productManager", nonEmptyOrDefault(rd.getProductManager(), "NA"));
		map.put("submittedBy", nonEmptyOrDefault(rd.getUserName(), "NA"));
		map.put("userId", nonEmptyOrDefault(rd.getUserId(), "NA"));
		map.put("designation", nonEmptyOrDefault(rd.getDesignation(), "NA"));
		map.put("description", nonEmptyOrDefault(rd.getDescription(), "NA"));
		map.put("note", nonEmptyOrDefault(rd.getRdNote(), ""));
		map.put("status", nonEmptyOrDefault(rd.getRDStatus(), "NA"));
		map.put("date", nonEmptyOrDefault(rd.getDate(), "NA"));
		Map<String, String> files = new LinkedHashMap<>();
		files.put("rdUpload", nonEmptyOrDefault(rd.getRdUpload(), ""));
		files.put("maskedPO", nonEmptyOrDefault(rd.getMaskedPOfile(), ""));
		files.put("scopeWork", nonEmptyOrDefault(rd.getScopeWork_File(), ""));
		files.put("rfp", nonEmptyOrDefault(rd.getRFP_File(), ""));
		files.put("other", nonEmptyOrDefault(rd.getOther_File(), ""));
		map.put("files", files);
		return map;
	}

	private static Map<String, Object> toUnderstandingMap(UnderstandingDoc ud) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", ud.getSR_NO());
		map.put("udId", nonEmptyOrDefault(ud.getUd_id(), "UD-" + ud.getSR_NO()));
		map.put("rdId", nonEmptyOrDefault(ud.getRd_id(), "NA"));
		map.put("poNumber", nonEmptyOrDefault(ud.getPOnumber(), "NA"));
		map.put("functionName", nonEmptyOrDefault(ud.getFunctionName(), "NA"));
		map.put("productSuite", nonEmptyOrDefault(ud.getProductSuite(), "NA"));
		map.put("securityTool", nonEmptyOrDefault(ud.getSecurityTool(), "NA"));
		map.put("productManager", nonEmptyOrDefault(ud.getProductManager(), "NA"));
		map.put("submittedBy", nonEmptyOrDefault(ud.getUsername(), "NA"));
		map.put("designation", nonEmptyOrDefault(ud.getDesignation(), "NA"));
		map.put("description", nonEmptyOrDefault(ud.getDescription(), "NA"));
		map.put("status", nonEmptyOrDefault(ud.getUDStatus(), "NA"));
		map.put("date", nonEmptyOrDefault(ud.getDate(), "NA"));
		map.put("teamLeader", nonEmptyOrDefault(ud.getTeam_Leader(), "NA"));
		map.put("developers", nonEmptyOrDefault(ud.getDevelopers(), "NA"));
		map.put("projectDesc", nonEmptyOrDefault(ud.getProjectDesc(), ""));
		map.put("projectObj", nonEmptyOrDefault(ud.getProjectObj(), ""));
		map.put("projectScope", nonEmptyOrDefault(ud.getProject_Scope(), ""));
		map.put("functionalRequirement", nonEmptyOrDefault(ud.getFunction_Requirement(), ""));
		map.put("nonFunctionalRequirement", nonEmptyOrDefault(ud.getNonFunction_Requirement(), ""));
		map.put("technicalRequirement", nonEmptyOrDefault(ud.getTechnical_Requirement(), ""));
		map.put("projectStartDate", nonEmptyOrDefault(ud.getProject_startDate(), ""));
		map.put("projectEndDate", nonEmptyOrDefault(ud.getProject_endDate(), ""));
		map.put("udNote", nonEmptyOrDefault(ud.getUdNote(), ""));
		map.put("rejectReason", nonEmptyOrDefault(ud.getRejectMDReason(), ""));
		map.put("rejectedBy", nonEmptyOrDefault(ud.getRejectedByMD(), ""));
		map.put("rejectedDate", nonEmptyOrDefault(ud.getRejectedMDDate(), ""));
		Map<String, String> files = new LinkedHashMap<>();
		files.put("udFile", nonEmptyOrDefault(ud.getUdFile(), ""));
		files.put("rdFile", nonEmptyOrDefault(ud.getRdFile(), ""));
		files.put("maskedPO", nonEmptyOrDefault(ud.getMaskedPOFile(), ""));
		files.put("scopeWork", nonEmptyOrDefault(ud.getScopeWork_File(), ""));
		files.put("rfp", nonEmptyOrDefault(ud.getRFP_File(), ""));
		files.put("other", nonEmptyOrDefault(ud.getOther_File(), ""));
		files.put("otherUd", nonEmptyOrDefault(ud.getOther_UDFile(), ""));
		map.put("files", files);
		return map;
	}

	private static Map<String, Object> toKickoffMap(ProjectKickOfMeeting kom) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", kom.getSR_NO());
		map.put("poNumber", nonEmptyOrDefault(kom.getPo_Number(), "NA"));
		map.put("udNumber", nonEmptyOrDefault(kom.getUD_number(), "NA"));
		map.put("projectHead", nonEmptyOrDefault(kom.getProjectHead(), "NA"));
		map.put("salesManager", nonEmptyOrDefault(kom.getSalesManager(), "NA"));
		map.put("productionManager", nonEmptyOrDefault(kom.getProductionManager(), "NA"));
		map.put("date", nonEmptyOrDefault(kom.getDate(), "NA"));
		map.put("typesMeeting", nonEmptyOrDefault(kom.getTypesMeeting(), "NA"));
		map.put("typesOfRooms", nonEmptyOrDefault(kom.getTypesOfRooms(), "NA"));
		map.put("roomCapacity", nonEmptyOrDefault(kom.getRoomCapacity(), "NA"));
		map.put("participants", nonEmptyOrDefault(kom.getPersonInMetting(), "NA"));
		map.put("status", nonEmptyOrDefault(kom.getStatus(), "NA"));
		map.put("generatedLink", nonEmptyOrDefault(kom.getGeneratedLink(), ""));
		map.put("uploadFile1", nonEmptyOrDefault(kom.getUploadFile1(), ""));
		map.put("uploadFile2", nonEmptyOrDefault(kom.getUploadFile2(), ""));
		return map;
	}

	private static String nonEmptyOrDefault(String value, String fallback) {
		return (value == null || value.trim().isEmpty()) ? fallback : value.trim();
	}

	private static String trimOrEmpty(String value) {
		return value == null ? "" : value.trim();
	}
}
