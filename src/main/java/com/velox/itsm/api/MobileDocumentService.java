package com.velox.itsm.api;

import static com.velox.itsm.api.MobileAdminSupport.nextId;
import static com.velox.itsm.api.MobileAdminSupport.optField;
import static com.velox.itsm.api.MobileAdminSupport.reqField;
import static com.velox.itsm.api.MobileAdminSupport.requireEntity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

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

import com.velox.itsm.api.MobileHierarchyResolver.DirectoryGraph;
import com.velox.itsm.api.MobileHierarchyResolver.ScopeResult;
import com.velox.itsm.api.MobileOpaqueCursor.CursorBinding;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.ProjectKickOfMeeting;
import com.velox.itsm.model.PurchaseOrder;
import com.velox.itsm.model.UnderstandingDoc;
import com.velox.itsm.model.loginmaster;
import com.velox.itsm.model.requirementDocument;

/**
 * Queries and updates Requirement Documents, Understanding Documents, and Kickoff Meetings in scm7.
 */
@Service
@Transactional
public class MobileDocumentService {

	private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
	private static final DateTimeFormatter DOC_DATETIME_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");

	private final SessionFactory sessionFactory;
	private final Path uploadRoot;
	private final MobileHierarchyResolver hierarchyResolver;
	private final MobileOpaqueCursor opaqueCursor;

	public MobileDocumentService(
			SessionFactory sessionFactory,
			@Value("${mobile.upload-dir:C:/SCM}") String uploadDir) {
		this(sessionFactory, uploadDir, new MobileHierarchyResolver(), new MobileOpaqueCursor());
	}

	public MobileDocumentService(
			SessionFactory sessionFactory,
			@Value("${mobile.upload-dir:C:/SCM}") String uploadDir,
			MobileHierarchyResolver hierarchyResolver) {
		this(sessionFactory, uploadDir, hierarchyResolver, new MobileOpaqueCursor());
	}

	@Autowired
	public MobileDocumentService(
			SessionFactory sessionFactory,
			@Value("${mobile.upload-dir:C:/SCM}") String uploadDir,
			MobileHierarchyResolver hierarchyResolver,
			MobileOpaqueCursor opaqueCursor) {
		this.sessionFactory = sessionFactory;
		this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
		this.hierarchyResolver = hierarchyResolver;
		this.opaqueCursor = opaqueCursor;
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
		requireDocReviewer(user);
		requirementDocument rd = currentSession().get(requirementDocument.class, id);
		if (rd == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "document_not_found",
					"Requirement document not found");
		}
		String decision = parseDecision(req);
		boolean siStage = isSiStageReview(user, req);
		String currentStatus = trimOrEmpty(rd.getRDStatus());

		if (siStage) {
			if (!"RD Pending For Approval".equalsIgnoreCase(currentStatus)) {
				throw new MobileApiException(HttpStatus.CONFLICT, "invalid_document_state",
						"Requirement document is not pending SI approval");
			}
			if ("approve".equals(decision)) {
				rd.setRDStatus("RD Approved By SI");
			} else {
				rd.setRDStatus("RD Rejected By SI");
				rd.setRdNote(requireRejectReason(req));
			}
		} else {
			if (!"RD Pending For Approval".equalsIgnoreCase(currentStatus)
					&& !"RD Approved By SI".equalsIgnoreCase(currentStatus)) {
				throw new MobileApiException(HttpStatus.CONFLICT, "invalid_document_state",
						"Requirement document is not pending approval");
			}
			if ("approve".equals(decision)) {
				rd.setRDStatus("RD Approved");
			} else {
				rd.setRDStatus("RD Rejected");
				rd.setRdNote(requireRejectReason(req));
			}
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
		requireDocReviewer(user);
		UnderstandingDoc ud = currentSession().get(UnderstandingDoc.class, id);
		if (ud == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "document_not_found",
					"Understanding document not found");
		}
		String decision = parseDecision(req);
		boolean siStage = isSiStageReview(user, req);
		String currentStatus = trimOrEmpty(ud.getUDStatus());

		if (siStage) {
			if (!"UD Pending For Approval".equalsIgnoreCase(currentStatus)) {
				throw new MobileApiException(HttpStatus.CONFLICT, "invalid_document_state",
						"Understanding document is not pending SI approval");
			}
			if ("approve".equals(decision)) {
				ud.setUDStatus("UD Approved By SI");
			} else {
				ud.setUDStatus("UD Rejected By SI");
				ud.setRejectMDReason(requireRejectReason(req));
				ud.setRejectedByMD(user.getUsername());
				ud.setRejectedMDDate(LocalDate.now().format(DATE_FORMAT));
			}
		} else {
			if (!"UD Pending For Approval".equalsIgnoreCase(currentStatus)
					&& !"UD Approved By SI".equalsIgnoreCase(currentStatus)) {
				throw new MobileApiException(HttpStatus.CONFLICT, "invalid_document_state",
						"Understanding document is not pending approval");
			}
			if ("approve".equals(decision)) {
				ud.setUDStatus("UD Approved By MD");
			} else {
				ud.setUDStatus("UD Rejected By MD");
				ud.setRejectMDReason(requireRejectReason(req));
				ud.setRejectedByMD(user.getUsername());
				ud.setRejectedMDDate(LocalDate.now().format(DATE_FORMAT));
			}
		}
		currentSession().update(ud);
		return toUnderstandingMap(ud);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listKickoffs(String statusFilter) {
		return listKickoffs(statusFilter, null);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listKickoffs(String statusFilter, MobileUserClaims user) {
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
		KickoffScope kickoffScope = user == null ? null : resolveKickoffScope(user);
		List<Map<String, Object>> list = new ArrayList<>(rows.size());
		for (ProjectKickOfMeeting kom : rows) {
			if (kickoffScope != null && !kickoffScope.canViewKickoff(kom)) {
				continue;
			}
			list.add(toKickoffMap(kom));
		}
		return list;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getDocumentPeopleOptions(
			MobileUserClaims user,
			Integer projectId,
			String purpose,
			Integer recordId,
			String q,
			String afterCursor) {
		requireDocumentAuthorAccess(user);
		String normalizedPurpose = trimOrEmpty(purpose).toLowerCase(Locale.ROOT);
		if (!"requirement".equals(normalizedPurpose) && !"understanding".equals(normalizedPurpose)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"purpose must be 'requirement' or 'understanding'");
		}
		if (projectId == null || projectId <= 0) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"projectId must be a positive project ID");
		}
		if (recordId != null && recordId <= 0) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"recordId must be a positive document ID");
		}

		DocumentContextScope ctx = resolveDocumentProjectContext(user, projectId);
		if (recordId != null) {
			validateDocumentRecordForProject(normalizedPurpose, recordId, ctx.project, ctx.company, ctx.allUsers);
		}

		String queryFilter = trimOrEmpty(q);
		String lowerQuery = queryFilter.toLowerCase(Locale.ROOT);
		CursorBinding binding = CursorBinding.forDocumentPeopleOptions(
				ctx.company, ctx.actor.getLOGINID(), normalizedPurpose, projectId, recordId, queryFilter);
		Integer afterId = opaqueCursor.decode(afterCursor, binding);

		List<Map<String, Object>> items = new ArrayList<>(MobileHierarchyResolver.DEFAULT_PAGE_SIZE);
		Integer nextLastId = null;
		boolean hasMore = false;
		for (Integer id : ctx.eligibleIds) {
			if (afterId != null && id <= afterId) continue;
			loginmaster emp = ctx.graph.activeById.get(id);
			if (emp == null) continue;
			String name = nonEmptyOrDefault(emp.getFULL_NAME(), trimOrEmpty(emp.getUSERNAME()));
			String username = trimOrEmpty(emp.getUSERNAME());
			String dept = nonEmptyOrDefault(emp.getDEPARTMENT(), "NA");
			String role = nonEmptyOrDefault(emp.getDESIGNATION(), nonEmptyOrDefault(emp.getROLE_TYPE(), "Employee"));
			if (!lowerQuery.isEmpty()
					&& !name.toLowerCase(Locale.ROOT).contains(lowerQuery)
					&& !username.toLowerCase(Locale.ROOT).contains(lowerQuery)
					&& !dept.toLowerCase(Locale.ROOT).contains(lowerQuery)
					&& !role.toLowerCase(Locale.ROOT).contains(lowerQuery)) {
				continue;
			}
			if (items.size() < MobileHierarchyResolver.DEFAULT_PAGE_SIZE) {
				Map<String, Object> item = new LinkedHashMap<>();
				item.put("id", emp.getLOGINID());
				item.put("name", name);
				item.put("role", role);
				item.put("department", dept);
				String leadName = resolveTeamLeadLabel(emp, ctx.projectState, ctx.graph);
				if (!leadName.isEmpty()) {
					item.put("teamLead", leadName);
				}
				String managerName = resolveManagerLabel(emp, ctx.projectState, ctx.graph);
				if (!managerName.isEmpty()) {
					item.put("manager", managerName);
				}
				items.add(item);
				nextLastId = emp.getLOGINID();
			} else {
				hasMore = true;
				break;
			}
		}

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("scope", ctx.scopeName);
		response.put("projectId", projectId);
		response.put("purpose", normalizedPurpose);
		if (recordId != null) {
			response.put("recordId", recordId);
		}
		response.put("items", items);
		response.put("nextCursor", hasMore && nextLastId != null
				? opaqueCursor.encode(nextLastId, binding)
				: null);
		return response;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getKickoffPeopleOptions(MobileUserClaims user, String q) {
		requireKickoffAccess(user);
		KickoffScope scope = resolveKickoffScope(user);
		String filter = trimOrEmpty(q).toLowerCase(Locale.ROOT);
		List<Map<String, Object>> items = new ArrayList<>();
		if (scope.activeActor != null) {
			for (Integer id : scope.scopeResult.memberIds) {
				loginmaster emp = scope.graph.activeById.get(id);
				if (emp == null) continue;
				String name = nonEmptyOrDefault(emp.getFULL_NAME(), trimOrEmpty(emp.getUSERNAME()));
				String dept = nonEmptyOrDefault(emp.getDEPARTMENT(), "NA");
				String role = nonEmptyOrDefault(emp.getDESIGNATION(), nonEmptyOrDefault(emp.getROLE_TYPE(), "Employee"));
				if (!filter.isEmpty()
						&& !name.toLowerCase(Locale.ROOT).contains(filter)
						&& !dept.toLowerCase(Locale.ROOT).contains(filter)
						&& !role.toLowerCase(Locale.ROOT).contains(filter)) {
					continue;
				}
				Map<String, Object> item = new LinkedHashMap<>();
				item.put("id", emp.getLOGINID());
				item.put("name", name);
				item.put("role", role);
				item.put("department", dept);
				items.add(item);
			}
		}
		Map<String, Object> response = new LinkedHashMap<>();
		response.put("scope", scope.scopeResult == null ? "team" : scope.scopeResult.scope);
		response.put("items", items);
		return response;
	}

	public Map<String, Object> scheduleKickoff(MobileKickoffRequest req, MobileUserClaims user) {
		requireKickoffAccess(user);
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

		KickoffScope kickoffScope = resolveKickoffScope(user);
		ResolvedParticipants projectHeadRes = kickoffScope.resolveAndAuthorizeParticipantList(
				nonEmptyOrDefault(req.getProjectHead(), user.getFullname()), "projectHead", false);
		ResolvedParticipants salesMgrRes = kickoffScope.resolveAndAuthorizeParticipantList(
				nonEmptyOrDefault(req.getSalesManager(), "NA"), "salesManager", false);
		ResolvedParticipants prodMgrRes = kickoffScope.resolveAndAuthorizeParticipantList(
				nonEmptyOrDefault(req.getProductionManager(), "NA"), "productionManager", false);
		ResolvedParticipants attendeesRes = kickoffScope.resolveAndAuthorizeParticipantList(
				nonEmptyOrDefault(req.getPersonInMeeting(), "NA"), "personInMeeting", true);

		Integer maxSrNo = (Integer) currentSession()
				.createQuery("SELECT MAX(SR_NO) FROM ProjectKickOfMeeting")
				.uniqueResult();
		int nextSrNo = maxSrNo == null ? 1 : maxSrNo + 1;

		ProjectKickOfMeeting kom = new ProjectKickOfMeeting();
		kom.setSR_NO(nextSrNo);
		kom.setProjectHead(projectHeadRes.formattedNames);
		kom.setSalesManager(salesMgrRes.formattedNames);
		kom.setProductionManager(prodMgrRes.formattedNames);
		kom.setDate(date);
		kom.setTypesMeeting(typesMeeting);
		kom.setTypesOfRooms(nonEmptyOrDefault(req.getTypesOfRooms(), "NA"));
		kom.setRoomCapacity(nonEmptyOrDefault(req.getRoomCapacity(), "NA"));
		kom.setPersonInMetting(attendeesRes.formattedNames);
		kom.setPo_Number(poNumber);
		kom.setUD_number(udNumber.isEmpty() ? "NA" : udNumber);
		kom.setGeneratedLink(nonEmptyOrDefault(req.getGeneratedLink(), ""));
		kom.setStatus("Scheduled");
		currentSession().save(kom);
		Map<String, Object> receipt = toKickoffMap(kom);
		if (!projectHeadRes.ids.isEmpty()) {
			receipt.put("projectHeadId", projectHeadRes.ids.get(0));
		}
		if (!salesMgrRes.ids.isEmpty()) {
			receipt.put("salesManagerId", salesMgrRes.ids.get(0));
		}
		if (!prodMgrRes.ids.isEmpty()) {
			receipt.put("productionManagerId", prodMgrRes.ids.get(0));
		}
		if (!attendeesRes.ids.isEmpty()) {
			receipt.put("participantIds", attendeesRes.ids);
		}
		return receipt;
	}

	public Map<String, Object> createRequirement(Map<String, Object> body, MobileUserClaims user) {
		requireDocumentAuthorAccess(user);
		Integer projectId = parseOptionalPositiveId(body == null ? null : body.get("projectId"), "projectId");
		DocumentContextScope ctx = resolveDocumentProjectContext(user, projectId);

		String poNumber = reqField(body, "poNumber");
		String productSuit = optField(body, "productSuit",
				ctx.project == null ? "" : trimOrEmpty(ctx.project.getPRODUCTSUIT()));
		if (productSuit.isEmpty()) {
			productSuit = reqField(body, "productSuit");
		}
		String securityTool = optField(body, "securityTool",
				ctx.project == null ? "" : trimOrEmpty(ctx.project.getPRODUCTTOOL()));
		if (securityTool.isEmpty()) {
			securityTool = reqField(body, "securityTool");
		}
		String functionName = optField(body, "functionName",
				ctx.project == null ? "Implementation" : nonEmptyOrDefault(ctx.project.getFUNCTION_NAME(), "Implementation"));

		String rawPmId = optField(body, "productManagerId", "");
		String rawPmName = optField(body, "productManager", "");
		ResolvedParticipant productManager = resolveOptionalDocumentPerson(
				rawPmId, rawPmName, "productManager", ctx,
				nonEmptyOrDefault(user.getFullname(), user.getUsername()));

		int srNo = nextId(currentSession(), "requirementDocument", "SR_NO");
		requirementDocument rd = new requirementDocument();
		rd.setSR_NO(srNo);
		rd.setRd_id(optField(body, "rdId", "RD-" + srNo));
		rd.setPOnumber(poNumber);
		rd.setProductSuitName(productSuit);
		rd.setSecurityTool(securityTool);
		rd.setProductManager(productManager.displayName);
		rd.setFunctionName(functionName);
		rd.setDesignation(optField(body, "designation", "NA"));
		rd.setUserName(nonEmptyOrDefault(user.getFullname(), user.getUsername()));
		rd.setUserId(nonEmptyOrDefault(user.getUsername(), "NA"));
		rd.setDescription(optField(body, "description", ""));
		rd.setAddrowdetails(optField(body, "addRowDetails", ""));
		rd.setRdNote(optField(body, "note", ""));
		rd.setDate(LocalDate.now().format(DATE_FORMAT));
		rd.setRDStatus("RD Pending For Approval");
		currentSession().save(rd);
		Map<String, Object> response = toRequirementMap(rd);
		if (projectId != null) {
			response.put("projectId", projectId);
		}
		if (productManager.loginId != null) {
			response.put("productManagerId", productManager.loginId);
		}
		return response;
	}

	public Map<String, Object> siReviewRequirement(int id, MobileDocumentReviewRequest req, MobileUserClaims user) {
		requireSiReviewer(user);
		requirementDocument rd = requireEntity(currentSession(), requirementDocument.class, id,
				"Requirement document not found");
		String decision = parseDecision(req);
		if ("approve".equals(decision)) {
			rd.setRDStatus("RD Approved By SI");
		} else {
			String reason = requireRejectReason(req);
			rd.setRDStatus("RD Rejected By SI");
			rd.setRdNote(reason);
		}
		currentSession().update(rd);
		return toRequirementMap(rd);
	}

	public Map<String, Object> createUnderstanding(Map<String, Object> body, MobileUserClaims user) {
		requireDocumentAuthorAccess(user);
		Integer projectId = parseOptionalPositiveId(body == null ? null : body.get("projectId"), "projectId");
		DocumentContextScope ctx = resolveDocumentProjectContext(user, projectId);

		String poNumber = reqField(body, "poNumber");
		String productSuite = optField(body, "productSuite",
				ctx.project == null ? "" : trimOrEmpty(ctx.project.getPRODUCTSUIT()));
		if (productSuite.isEmpty()) {
			productSuite = reqField(body, "productSuite");
		}
		String securityTool = optField(body, "securityTool",
				ctx.project == null ? "" : trimOrEmpty(ctx.project.getPRODUCTTOOL()));
		if (securityTool.isEmpty()) {
			securityTool = reqField(body, "securityTool");
		}

		ResolvedParticipant productManager = resolveOptionalDocumentPerson(
				optField(body, "productManagerId", ""),
				optField(body, "productManager", ""),
				"productManager", ctx, nonEmptyOrDefault(user.getFullname(), user.getUsername()));
		String rawTeamLeadId = optField(body, "teamLeadId", optField(body, "teamLeaderId", ""));
		ResolvedParticipant teamLeader = resolveOptionalDocumentPerson(
				rawTeamLeadId, optField(body, "teamLeader", ""),
				"teamLeader", ctx, "NA");
		ResolvedParticipants developers = resolveOptionalDocumentPersonList(
				body == null ? null : body.get("developerIds"),
				optField(body, "developers", ""),
				"developers", ctx);

		int srNo = nextId(currentSession(), "UnderstandingDoc", "SR_NO");
		UnderstandingDoc ud = new UnderstandingDoc();
		ud.setSR_NO(srNo);
		ud.setUd_id(optField(body, "udId", "UD-" + srNo));
		ud.setRd_id(optField(body, "rdId", "NA"));
		ud.setPOnumber(poNumber);
		ud.setProductSuite(productSuite);
		ud.setSecurityTool(securityTool);
		ud.setProductManager(productManager.displayName);
		ud.setFunctionName(optField(body, "functionName",
				ctx.project == null ? "Implementation" : nonEmptyOrDefault(ctx.project.getFUNCTION_NAME(), "Implementation")));
		ud.setDesignation(optField(body, "designation", "NA"));
		ud.setUsername(nonEmptyOrDefault(user.getFullname(), user.getUsername()));
		ud.setUserID(nonEmptyOrDefault(user.getUsername(), "NA"));
		ud.setDescription(optField(body, "description", ""));
		ud.setNewRow(optField(body, "newRow", ""));
		ud.setTeam_Leader(teamLeader.displayName);
		ud.setDevelopers(developers.formattedNames);
		ud.setUdNote(optField(body, "udNote", ""));
		ud.setRdNote(optField(body, "rdNote", ""));
		ud.setProjectDesc(optField(body, "projectDesc", ""));
		ud.setProjectObj(optField(body, "projectObj", ""));
		ud.setProject_Scope(optField(body, "projectScope", ""));
		ud.setFunction_Requirement(optField(body, "functionalRequirement", ""));
		ud.setNonFunction_Requirement(optField(body, "nonFunctionalRequirement", ""));
		ud.setTechnical_Requirement(optField(body, "technicalRequirement", ""));
		ud.setProject_startDate(optField(body, "projectStartDate", ""));
		ud.setProject_endDate(optField(body, "projectEndDate", ""));
		ud.setDate(LocalDate.now().format(DATE_FORMAT));
		ud.setUDStatus("UD Pending For Approval");
		currentSession().save(ud);
		Map<String, Object> response = toUnderstandingMap(ud);
		if (projectId != null) {
			response.put("projectId", projectId);
		}
		if (productManager.loginId != null) {
			response.put("productManagerId", productManager.loginId);
		}
		if (teamLeader.loginId != null) {
			response.put("teamLeadId", teamLeader.loginId);
		}
		if (!developers.ids.isEmpty()) {
			response.put("developerIds", developers.ids);
		}
		return response;
	}

	public Map<String, Object> siReviewUnderstanding(int id, MobileDocumentReviewRequest req, MobileUserClaims user) {
		requireSiReviewer(user);
		UnderstandingDoc ud = requireEntity(currentSession(), UnderstandingDoc.class, id,
				"Understanding document not found");
		String decision = parseDecision(req);
		if ("approve".equals(decision)) {
			ud.setUDStatus("UD Approved By SI");
		} else {
			String reason = requireRejectReason(req);
			ud.setUDStatus("UD Rejected By SI");
			ud.setUdNote(reason);
		}
		currentSession().update(ud);
		return toUnderstandingMap(ud);
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getKickoff(int id) {
		return getKickoff(id, null);
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getKickoff(int id, MobileUserClaims user) {
		ProjectKickOfMeeting kom = requireEntity(currentSession(), ProjectKickOfMeeting.class, id,
				"Kickoff meeting not found");
		if (user != null) {
			KickoffScope scope = resolveKickoffScope(user);
			if (!scope.canViewKickoff(kom)) {
				throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
						"Kickoff meeting is outside your authorized scope");
			}
		}
		return toKickoffMap(kom);
	}

	public Map<String, Object> updateKickoffStatus(int id, Map<String, Object> body, MobileUserClaims user) {
		String status = reqField(body, "status");
		ProjectKickOfMeeting kom = requireEntity(currentSession(), ProjectKickOfMeeting.class, id,
				"Kickoff meeting not found");
		kom.setStatus(status);
		String newDate = optField(body, "date", "");
		if (!newDate.isEmpty()) {
			kom.setDate(newDate);
		}
		String link = optField(body, "generatedLink", "");
		if (!link.isEmpty()) {
			kom.setGeneratedLink(link);
		}
		currentSession().update(kom);
		return toKickoffMap(kom);
	}

	private static void requireSiReviewer(MobileUserClaims user) {
		String role = trimOrEmpty(user.getRole());
		boolean allowed = "Admin".equalsIgnoreCase(role)
				|| "MD".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role)
				|| "Implementor".equalsIgnoreCase(role)
				|| "SI".equalsIgnoreCase(role)
				|| "Project_Manager".equalsIgnoreCase(role);
		if (!allowed) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Your role is not authorized to perform SI review");
		}
	}

	public Map<String, Object> uploadRequirementFile(int id, String slot, MultipartFile file) {
		requirementDocument rd = currentSession().get(requirementDocument.class, id);
		if (rd == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "document_not_found",
					"Requirement document not found");
		}
		String normalizedSlot = normalizeSlot(slot, "rdUpload");
		String storedFilename = saveUploadedFile(file, "rd-" + id);
		switch (normalizedSlot) {
			case "rdupload":
				rd.setRdUpload(storedFilename);
				break;
			case "maskedpo":
				rd.setMaskedPOfile(storedFilename);
				break;
			case "scopework":
				rd.setScopeWork_File(storedFilename);
				break;
			case "rfp":
				rd.setRFP_File(storedFilename);
				break;
			case "other":
				rd.setOther_File(storedFilename);
				break;
			default:
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_slot",
						"slot must be one of: rdUpload, maskedPO, scopeWork, rfp, other");
		}
		currentSession().update(rd);
		return toRequirementMap(rd);
	}

	@Transactional(readOnly = true)
	public MobileFileResource downloadRequirementFile(int id, String slot) {
		requirementDocument rd = currentSession().get(requirementDocument.class, id);
		if (rd == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "document_not_found",
					"Requirement document not found");
		}
		String storedName;
		switch (normalizeSlot(slot, "rdUpload")) {
			case "rdupload":
				storedName = rd.getRdUpload();
				break;
			case "maskedpo":
				storedName = rd.getMaskedPOfile();
				break;
			case "scopework":
				storedName = rd.getScopeWork_File();
				break;
			case "rfp":
				storedName = rd.getRFP_File();
				break;
			case "other":
				storedName = rd.getOther_File();
				break;
			default:
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_slot",
						"slot must be one of: rdUpload, maskedPO, scopeWork, rfp, other");
		}
		return openStoredFile(storedName);
	}

	public Map<String, Object> uploadUnderstandingFile(int id, String slot, MultipartFile file) {
		UnderstandingDoc ud = currentSession().get(UnderstandingDoc.class, id);
		if (ud == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "document_not_found",
					"Understanding document not found");
		}
		String normalizedSlot = normalizeSlot(slot, "udFile");
		String storedFilename = saveUploadedFile(file, "ud-" + id);
		switch (normalizedSlot) {
			case "udfile":
				ud.setUdFile(storedFilename);
				break;
			case "otherud":
				ud.setOther_UDFile(storedFilename);
				break;
			case "rdfile":
				ud.setRdFile(storedFilename);
				break;
			case "maskedpo":
				ud.setMaskedPOFile(storedFilename);
				break;
			case "scopework":
				ud.setScopeWork_File(storedFilename);
				break;
			case "rfp":
				ud.setRFP_File(storedFilename);
				break;
			case "other":
				ud.setOther_File(storedFilename);
				break;
			default:
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_slot",
						"slot must be one of: udFile, otherUd, rdFile, maskedPO, scopeWork, rfp, other");
		}
		currentSession().update(ud);
		return toUnderstandingMap(ud);
	}

	@Transactional(readOnly = true)
	public MobileFileResource downloadUnderstandingFile(int id, String slot) {
		UnderstandingDoc ud = currentSession().get(UnderstandingDoc.class, id);
		if (ud == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "document_not_found",
					"Understanding document not found");
		}
		String storedName;
		switch (normalizeSlot(slot, "udFile")) {
			case "udfile":
				storedName = ud.getUdFile();
				break;
			case "otherud":
				storedName = ud.getOther_UDFile();
				break;
			case "rdfile":
				storedName = ud.getRdFile();
				break;
			case "maskedpo":
				storedName = ud.getMaskedPOFile();
				break;
			case "scopework":
				storedName = ud.getScopeWork_File();
				break;
			case "rfp":
				storedName = ud.getRFP_File();
				break;
			case "other":
				storedName = ud.getOther_File();
				break;
			default:
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_slot",
						"slot must be one of: udFile, otherUd, rdFile, maskedPO, scopeWork, rfp, other");
		}
		return openStoredFile(storedName);
	}

	private String saveUploadedFile(MultipartFile file, String prefix) {
		if (file == null || file.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_file", "A non-empty file is required");
		}
		String original = trimOrEmpty(file.getOriginalFilename());
		String baseLeaf = Paths.get(original.isEmpty() ? "attachment.bin" : original).getFileName().toString();
		String sanitized = baseLeaf.replaceAll("[^A-Za-z0-9._-]", "_");
		String finalName = prefix + "_" + sanitized;
		try {
			Files.createDirectories(uploadRoot);
			Path destination = uploadRoot.resolve(finalName).normalize();
			if (!destination.startsWith(uploadRoot)) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_filename", "Invalid file name");
			}
			Files.copy(file.getInputStream(), destination, StandardCopyOption.REPLACE_EXISTING);
			return finalName;
		} catch (IOException ex) {
			throw new MobileApiException(HttpStatus.INTERNAL_SERVER_ERROR, "file_save_error",
					"Failed to save uploaded attachment");
		}
	}

	private MobileFileResource openStoredFile(String storedName) {
		String cleanName = trimOrEmpty(storedName);
		if (cleanName.isEmpty() || "NA".equalsIgnoreCase(cleanName)) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "file_not_found",
					"No attachment is stored for this slot");
		}
		String leaf = Paths.get(cleanName).getFileName().toString();
		Path resolved = uploadRoot.resolve(leaf).normalize();
		if (!resolved.startsWith(uploadRoot) || !Files.exists(resolved) || !Files.isRegularFile(resolved)) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "file_not_found",
					"Attachment file not found on server storage");
		}
		try {
			long length = Files.size(resolved);
			InputStreamResource resource = new InputStreamResource(Files.newInputStream(resolved));
			return new MobileFileResource(resolved.getFileName().toString(), length, resource);
		} catch (IOException ex) {
			throw new MobileApiException(HttpStatus.INTERNAL_SERVER_ERROR, "file_read_error",
					"Failed to read attachment file");
		}
	}

	private static String normalizeSlot(String slot, String fallback) {
		String s = trimOrEmpty(slot);
		return (s.isEmpty() ? fallback : s).toLowerCase(Locale.ROOT);
	}

	public static final class MobileFileResource {
		private final String filename;
		private final long contentLength;
		private final InputStreamResource resource;

		public MobileFileResource(String filename, long contentLength, InputStreamResource resource) {
			this.filename = filename;
			this.contentLength = contentLength;
			this.resource = resource;
		}

		public String getFilename() {
			return filename;
		}

		public long getContentLength() {
			return contentLength;
		}

		public InputStreamResource getResource() {
			return resource;
		}
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	@SuppressWarnings("unchecked")
	private PurchaseOrder findPurchaseOrderByVlxId(String poNumber) {
		Query query = currentSession().createQuery("FROM PurchaseOrder WHERE vlx_id = :poNumber");
		query.setParameter("poNumber", poNumber);
		query.setMaxResults(1);
		List<PurchaseOrder> rows = query.list();
		return rows.isEmpty() ? null : rows.get(0);
	}

	@SuppressWarnings("unchecked")
	private requirementDocument findRequirementByIdOrRdId(String rdId) {
		Query query = currentSession().createQuery("FROM requirementDocument WHERE rd_id = :rdId");
		query.setParameter("rdId", rdId);
		query.setMaxResults(1);
		List<requirementDocument> rows = query.list();
		if (!rows.isEmpty()) {
			return rows.get(0);
		}
		if (rdId.matches("\\d+")) {
			return currentSession().get(requirementDocument.class, Integer.parseInt(rdId));
		}
		return null;
	}

	private static void requireDocReviewer(MobileUserClaims user) {
		String role = trimOrEmpty(user.getRole());
		if (!isMdOrAdminRole(role) && !isSiRole(role)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Your role is not authorized to review this document");
		}
	}

	private static boolean isSiStageReview(MobileUserClaims user, MobileDocumentReviewRequest req) {
		String role = trimOrEmpty(user.getRole());
		if (!isMdOrAdminRole(role)) {
			return isSiRole(role);
		}
		return req != null && "SI".equalsIgnoreCase(trimOrEmpty(req.getStage()));
	}

	private static boolean isMdOrAdminRole(String role) {
		return "MD".equalsIgnoreCase(role) || "Admin".equalsIgnoreCase(role);
	}

	private static boolean isSiRole(String role) {
		return "SI".equalsIgnoreCase(role)
				|| "Sales_Initiator".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role)
				|| "Implementor".equalsIgnoreCase(role);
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

	private static void requireDocumentAuthorAccess(MobileUserClaims user) {
		if (user == null) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Authentication required");
		}
		String role = trimOrEmpty(user.getRole());
		boolean allowed = "MD".equalsIgnoreCase(role)
				|| "Admin".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role)
				|| "Project Manager".equalsIgnoreCase(role)
				|| "Project_Manager".equalsIgnoreCase(role)
				|| "Team Lead".equalsIgnoreCase(role)
				|| "Implementor".equalsIgnoreCase(role)
				|| "Sales_Initiator".equalsIgnoreCase(role)
				|| "Sales_Manager".equalsIgnoreCase(role)
				|| "SI".equalsIgnoreCase(role)
				|| MobileRoleGuard.hasPermission(user, "projects.requirements-submitted")
				|| MobileRoleGuard.hasPermission(user, "projects.requirement-review")
				|| MobileRoleGuard.hasPermission(user, "projects.understanding-review")
				|| MobileRoleGuard.hasPermission(user, "documents.author");
		if (!allowed) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Your role is not authorized to author project documents");
		}
	}

	private static void requireKickoffAccess(MobileUserClaims user) {
		if (user == null) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Authentication required");
		}
		String role = trimOrEmpty(user.getRole());
		boolean allowed = "MD".equalsIgnoreCase(role)
				|| "Admin".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role)
				|| "Project Manager".equalsIgnoreCase(role)
				|| "Project_Manager".equalsIgnoreCase(role)
				|| "Team Lead".equalsIgnoreCase(role)
				|| "Implementor".equalsIgnoreCase(role)
				|| "Sales_Initiator".equalsIgnoreCase(role)
				|| "Sales_Manager".equalsIgnoreCase(role)
				|| "SI".equalsIgnoreCase(role)
				|| MobileRoleGuard.hasPermission(user, "PMS")
				|| MobileRoleGuard.hasPermission(user, "Projects")
				|| MobileRoleGuard.hasPermission(user, "projects.kickoff-schedule");
		if (!allowed) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Your role is not authorized to access kickoff scheduling");
		}
	}

	private static Integer parseOptionalPositiveId(Object rawValue, String fieldName) {
		if (rawValue == null) {
			return null;
		}
		if (rawValue instanceof Number) {
			int val = ((Number) rawValue).intValue();
			if (val <= 0) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
						fieldName + " must be a positive integer");
			}
			return val;
		}
		String text = trimOrEmpty(rawValue.toString());
		if (text.isEmpty()) {
			return null;
		}
		try {
			int val = Integer.parseInt(text);
			if (val <= 0) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
						fieldName + " must be a positive integer");
			}
			return val;
		} catch (NumberFormatException ex) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					fieldName + " must be a positive integer");
		}
	}

	@SuppressWarnings("unchecked")
	private DocumentContextScope resolveDocumentProjectContext(MobileUserClaims user, Integer projectId) {
		String company = trimOrEmpty(user.getCompany());
		String username = trimOrEmpty(user.getUsername());
		if (company.isEmpty() || username.isEmpty()) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "unauthorized",
					"Authenticated account is missing its username or company");
		}
		List<loginmaster> allUsers = currentSession().createQuery(
				"FROM loginmaster ORDER BY LOGINID ASC", loginmaster.class)
				.list();
		List<loginmaster> companyUsers = new ArrayList<>();
		loginmaster activeActor = null;
		for (loginmaster emp : allUsers) {
			if (company.equalsIgnoreCase(trimOrEmpty(emp.getCOMPANY()))) {
				companyUsers.add(emp);
				if (MobileReportingLine.isActive(emp)
						&& username.equalsIgnoreCase(trimOrEmpty(emp.getUSERNAME()))) {
					activeActor = emp;
				}
			}
		}
		if (activeActor == null) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "account_unresolved",
					"Authenticated employee account could not be resolved uniquely");
		}
		DirectoryGraph graph = hierarchyResolver.buildGraph(company, companyUsers);
		List<MobileProjectApiState> projects = currentSession().createQuery(
				"FROM MobileProjectApiState WHERE LOWER(company) = LOWER(:company) ORDER BY projectSrNo ASC",
				MobileProjectApiState.class)
				.setParameter("company", company)
				.list();
		Map<Integer, Set<Integer>> assigneesByProject = loadAssigneesByProject(company);

		if (projectId == null) {
			ScopeResult dirScope = hierarchyResolver.resolveDirectoryScope(
					activeActor, graph, projects, assigneesByProject);
			return new DocumentContextScope(
					company, activeActor, graph, null, null,
					dirScope.scope, new TreeSet<>(dirScope.memberIds), allUsers);
		}

		ProjectData project = requireEntity(currentSession(), ProjectData.class, projectId, "Project not found");
		MobileProjectApiState projectState = currentSession().get(MobileProjectApiState.class, projectId);
		if (!projectBelongsToCompany(project, projectState, company, allUsers)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Project is outside the authenticated company");
		}

		String role = trimOrEmpty(user.getRole());
		boolean isMd = "MD".equalsIgnoreCase(role);
		boolean isAdmin = "Admin".equalsIgnoreCase(role);
		boolean isDeliveryStaff = "Implementor".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role)
				|| "Sales_Initiator".equalsIgnoreCase(role)
				|| "Sales_Manager".equalsIgnoreCase(role)
				|| "SI".equalsIgnoreCase(role);

		if (projectState != null) {
			int pmId = projectState.getProjectManagerLoginId();
			Integer leadId = projectState.getTeamLeadLoginId();
			boolean isPm = pmId == activeActor.getLOGINID();
			boolean isLead = leadId != null && leadId == activeActor.getLOGINID();
			boolean inProjectHierarchy = isDeliveryStaff && (graph.isInSubtree(pmId, activeActor.getLOGINID())
					|| graph.isInSubtree(activeActor.getLOGINID(), pmId)
					|| matchesEmployeeName(project.getSUBMITTEDBY(), activeActor, companyUsers));
			if (!isMd && !isAdmin && !isPm && !isLead && !inProjectHierarchy) {
				throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
						"You do not have document authoring access for this project");
			}

			TreeSet<Integer> eligible = new TreeSet<>();
			if (graph.activeById.containsKey(pmId)) {
				eligible.add(pmId);
			}
			if (leadId != null && graph.activeById.containsKey(leadId)) {
				eligible.add(leadId);
				eligible.addAll(graph.collectSubtree(leadId));
			} else if (graph.activeById.containsKey(pmId)) {
				eligible.addAll(graph.collectSubtree(pmId));
			}
			for (Integer assigneeId : assigneesByProject.getOrDefault(projectId, Collections.emptySet())) {
				if (graph.activeById.containsKey(assigneeId)) {
					eligible.add(assigneeId);
				}
			}
			return new DocumentContextScope(
					company, activeActor, graph, project, projectState,
					"project", eligible, allUsers);
		}

		ScopeResult dirScope = hierarchyResolver.resolveDirectoryScope(
				activeActor, graph, projects, assigneesByProject);
		boolean legacyAllowed = isMd || isAdmin
				|| matchesEmployeeName(project.getSUBMITTEDBY(), activeActor, companyUsers)
				|| isDeliveryStaff;
		if (!legacyAllowed) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have document authoring access for this project");
		}
		return new DocumentContextScope(
				company, activeActor, graph, project, null,
				dirScope.scope, new TreeSet<>(dirScope.memberIds), allUsers);
	}

	private void validateDocumentRecordForProject(
			String purpose,
			int recordId,
			ProjectData project,
			String company,
			List<loginmaster> allUsers) {
		String projectSuit = trimOrEmpty(project.getPRODUCTSUIT());
		String projectTool = trimOrEmpty(project.getPRODUCTTOOL());
		if ("requirement".equals(purpose)) {
			requirementDocument rd = currentSession().get(requirementDocument.class, recordId);
			if (rd == null) {
				throw new MobileApiException(HttpStatus.NOT_FOUND, "document_not_found",
						"Requirement document not found");
			}
			checkRecordCompany(rd.getUserName(), rd.getProductManager(), company, allUsers);
			String rdSuit = trimOrEmpty(rd.getProductSuitName());
			String rdTool = trimOrEmpty(rd.getSecurityTool());
			if ((!rdSuit.isEmpty() && !"NA".equalsIgnoreCase(rdSuit) && !rdSuit.equalsIgnoreCase(projectSuit))
					|| (!rdTool.isEmpty() && !"NA".equalsIgnoreCase(rdTool) && !rdTool.equalsIgnoreCase(projectTool))) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
						"recordId does not belong to the specified project");
			}
		} else {
			UnderstandingDoc ud = currentSession().get(UnderstandingDoc.class, recordId);
			if (ud == null) {
				throw new MobileApiException(HttpStatus.NOT_FOUND, "document_not_found",
						"Understanding document not found");
			}
			checkRecordCompany(ud.getUsername(), ud.getProductManager(), company, allUsers);
			String udSuit = trimOrEmpty(ud.getProductSuite());
			String udTool = trimOrEmpty(ud.getSecurityTool());
			if ((!udSuit.isEmpty() && !"NA".equalsIgnoreCase(udSuit) && !udSuit.equalsIgnoreCase(projectSuit))
					|| (!udTool.isEmpty() && !"NA".equalsIgnoreCase(udTool) && !udTool.equalsIgnoreCase(projectTool))) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
						"recordId does not belong to the specified project");
			}
		}
	}

	private static void checkRecordCompany(
			String submittedBy, String productManager, String company, List<loginmaster> allUsers) {
		for (String name : new String[] { submittedBy, productManager }) {
			String trimmed = trimOrEmpty(name);
			if (trimmed.isEmpty() || "NA".equalsIgnoreCase(trimmed)) continue;
			boolean matchedSameCompany = false;
			boolean matchedOtherCompany = false;
			for (loginmaster emp : allUsers) {
				if (trimmed.equalsIgnoreCase(trimOrEmpty(emp.getFULL_NAME()))
						|| trimmed.equalsIgnoreCase(trimOrEmpty(emp.getUSERNAME()))) {
					if (company.equalsIgnoreCase(trimOrEmpty(emp.getCOMPANY()))) {
						matchedSameCompany = true;
					} else {
						matchedOtherCompany = true;
					}
				}
			}
			if (!matchedSameCompany && matchedOtherCompany) {
				throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
						"Document record is outside the authenticated company");
			}
		}
	}

	private static boolean projectBelongsToCompany(
			ProjectData project, MobileProjectApiState state, String company, List<loginmaster> allUsers) {
		if (state != null) {
			return company.equalsIgnoreCase(trimOrEmpty(state.getCompany()));
		}
		String submittedBy = trimOrEmpty(project.getSUBMITTEDBY());
		if (submittedBy.isEmpty() || "NA".equalsIgnoreCase(submittedBy)) {
			return true;
		}
		boolean matchedSame = false;
		boolean matchedOther = false;
		for (loginmaster emp : allUsers) {
			if (submittedBy.equalsIgnoreCase(trimOrEmpty(emp.getFULL_NAME()))
					|| submittedBy.equalsIgnoreCase(trimOrEmpty(emp.getUSERNAME()))) {
				if (company.equalsIgnoreCase(trimOrEmpty(emp.getCOMPANY()))) {
					matchedSame = true;
				} else {
					matchedOther = true;
				}
			}
		}
		return matchedSame || !matchedOther;
	}

	private static boolean matchesEmployeeName(String name, loginmaster actor, List<loginmaster> companyUsers) {
		String trimmed = trimOrEmpty(name);
		if (trimmed.isEmpty() || "NA".equalsIgnoreCase(trimmed)) {
			return false;
		}
		if (!trimmed.equalsIgnoreCase(trimOrEmpty(actor.getFULL_NAME()))) {
			return false;
		}
		int count = 0;
		for (loginmaster emp : companyUsers) {
			if (trimmed.equalsIgnoreCase(trimOrEmpty(emp.getFULL_NAME()))) {
				count++;
			}
		}
		return count == 1;
	}

	private static ResolvedParticipant resolveOptionalDocumentPerson(
			String rawId, String rawName, String fieldName, DocumentContextScope ctx, String defaultDisplay) {
		String idText = trimOrEmpty(rawId);
		String nameText = trimOrEmpty(rawName);
		if (!idText.isEmpty()) {
			return resolveDocumentToken(idText, fieldName, ctx, true);
		}
		if (nameText.isEmpty() || "NA".equalsIgnoreCase(nameText)) {
			return new ResolvedParticipant(null, defaultDisplay);
		}
		return resolveDocumentToken(nameText, fieldName, ctx, false);
	}

	private static ResolvedParticipants resolveOptionalDocumentPersonList(
			Object rawIdsObj, String rawNames, String fieldName, DocumentContextScope ctx) {
		List<String> tokens = new ArrayList<>();
		boolean idsOnly = false;
		if (rawIdsObj instanceof List<?>) {
			idsOnly = true;
			for (Object item : (List<?>) rawIdsObj) {
				if (item != null && !trimOrEmpty(item.toString()).isEmpty()) {
					tokens.add(trimOrEmpty(item.toString()));
				}
			}
		} else if (rawIdsObj != null && !trimOrEmpty(rawIdsObj.toString()).isEmpty()) {
			idsOnly = true;
			for (String part : rawIdsObj.toString().split(",")) {
				String t = trimOrEmpty(part);
				if (!t.isEmpty()) tokens.add(t);
			}
		} else if (!trimOrEmpty(rawNames).isEmpty() && !"NA".equalsIgnoreCase(trimOrEmpty(rawNames))) {
			for (String part : rawNames.split(",")) {
				String t = trimOrEmpty(part);
				if (!t.isEmpty() && !"NA".equalsIgnoreCase(t)) tokens.add(t);
			}
		}
		if (tokens.isEmpty()) {
			return new ResolvedParticipants("NA", List.of());
		}
		List<String> names = new ArrayList<>(tokens.size());
		List<Integer> ids = new ArrayList<>(tokens.size());
		for (String token : tokens) {
			ResolvedParticipant rp = resolveDocumentToken(token, fieldName, ctx, idsOnly);
			names.add(rp.displayName);
			if (rp.loginId != null) {
				ids.add(rp.loginId);
			}
		}
		return new ResolvedParticipants(String.join(", ", names), ids);
	}

	private static ResolvedParticipant resolveDocumentToken(
			String token, String fieldName, DocumentContextScope ctx, boolean requireNumericId) {
		if (requireNumericId && !token.matches("\\d+")) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					fieldName + " ID must be a positive integer");
		}
		if (token.matches("\\d+")) {
			int id = Integer.parseInt(token);
			loginmaster emp = ctx.graph.activeById.get(id);
			if (emp == null || !ctx.eligibleIds.contains(id)) {
				throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
						fieldName + " employee ID is outside your authorized scope");
			}
			return new ResolvedParticipant(id, nonEmptyOrDefault(emp.getFULL_NAME(), trimOrEmpty(emp.getUSERNAME())));
		}

		List<loginmaster> companyMatches = new ArrayList<>();
		boolean matchedOtherCompany = false;
		for (loginmaster candidate : ctx.allUsers) {
			if (token.equalsIgnoreCase(trimOrEmpty(candidate.getFULL_NAME()))
					|| token.equalsIgnoreCase(trimOrEmpty(candidate.getUSERNAME()))) {
				if (ctx.company.equalsIgnoreCase(trimOrEmpty(candidate.getCOMPANY()))) {
					if (MobileReportingLine.isActive(candidate)) {
						companyMatches.add(candidate);
					}
				} else {
					matchedOtherCompany = true;
				}
			}
		}
		if (companyMatches.isEmpty()) {
			if (matchedOtherCompany) {
				throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
						fieldName + " is outside the authenticated company scope");
			}
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					fieldName + " must identify an active employee in scope");
		}
		if (companyMatches.size() > 1) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "ambiguous_employee",
					fieldName + " matches multiple employees; submit an employee ID");
		}
		loginmaster match = companyMatches.get(0);
		if (!ctx.eligibleIds.contains(match.getLOGINID())) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					fieldName + " is outside your authorized scope");
		}
		return new ResolvedParticipant(match.getLOGINID(),
				nonEmptyOrDefault(match.getFULL_NAME(), trimOrEmpty(match.getUSERNAME())));
	}

	private static String resolveTeamLeadLabel(
			loginmaster emp, MobileProjectApiState projectState, DirectoryGraph graph) {
		if (projectState != null && projectState.getTeamLeadLoginId() != null) {
			loginmaster lead = graph.activeById.get(projectState.getTeamLeadLoginId());
			if (lead != null && lead.getLOGINID() != emp.getLOGINID()) {
				return nonEmptyOrDefault(lead.getFULL_NAME(), trimOrEmpty(lead.getUSERNAME()));
			}
		}
		Integer mgrId = graph.managerById.get(emp.getLOGINID());
		loginmaster mgr = mgrId == null ? null : graph.activeById.get(mgrId);
		if (mgr != null && "Team Lead".equalsIgnoreCase(trimOrEmpty(mgr.getROLE_TYPE()))) {
			return nonEmptyOrDefault(mgr.getFULL_NAME(), trimOrEmpty(mgr.getUSERNAME()));
		}
		return "";
	}

	private static String resolveManagerLabel(
			loginmaster emp, MobileProjectApiState projectState, DirectoryGraph graph) {
		if (projectState != null) {
			loginmaster pm = graph.activeById.get(projectState.getProjectManagerLoginId());
			if (pm != null && pm.getLOGINID() != emp.getLOGINID()) {
				return nonEmptyOrDefault(pm.getFULL_NAME(), trimOrEmpty(pm.getUSERNAME()));
			}
		}
		Integer mgrId = graph.managerById.get(emp.getLOGINID());
		loginmaster mgr = mgrId == null ? null : graph.activeById.get(mgrId);
		return mgr == null ? "" : nonEmptyOrDefault(mgr.getFULL_NAME(), trimOrEmpty(mgr.getUSERNAME()));
	}

	@SuppressWarnings("unchecked")
	private Map<Integer, Set<Integer>> loadAssigneesByProject(String company) {
		List<Object[]> taskRows = currentSession().createQuery(
				"SELECT t.PROJECT_ID, s.assigneeLoginId FROM DaywiseTask t, MobileTaskApiState s "
						+ "WHERE t.SR_NO = s.taskSrNo AND t.PROJECT_ID IS NOT NULL "
						+ "AND LOWER(s.company) = LOWER(:company) AND s.assigneeLoginId IS NOT NULL")
				.setParameter("company", company)
				.list();
		Map<Integer, Set<Integer>> assigneesByProject = new HashMap<>();
		for (Object[] row : taskRows) {
			Integer pid = (Integer) row[0];
			Integer aid = (Integer) row[1];
			if (pid != null && aid != null) {
				assigneesByProject.computeIfAbsent(pid, k -> new HashSet<>()).add(aid);
			}
		}
		return assigneesByProject;
	}

	private static final class DocumentContextScope {
		final String company;
		final loginmaster actor;
		final DirectoryGraph graph;
		final ProjectData project;
		final MobileProjectApiState projectState;
		final String scopeName;
		final TreeSet<Integer> eligibleIds;
		final List<loginmaster> allUsers;

		DocumentContextScope(
				String company,
				loginmaster actor,
				DirectoryGraph graph,
				ProjectData project,
				MobileProjectApiState projectState,
				String scopeName,
				TreeSet<Integer> eligibleIds,
				List<loginmaster> allUsers) {
			this.company = company;
			this.actor = actor;
			this.graph = graph;
			this.project = project;
			this.projectState = projectState;
			this.scopeName = scopeName;
			this.eligibleIds = eligibleIds;
			this.allUsers = allUsers;
		}
	}

	private static final class ResolvedParticipant {
		final Integer loginId;
		final String displayName;

		ResolvedParticipant(Integer loginId, String displayName) {
			this.loginId = loginId;
			this.displayName = displayName;
		}
	}

	private static final class ResolvedParticipants {
		final String formattedNames;
		final List<Integer> ids;

		ResolvedParticipants(String formattedNames, List<Integer> ids) {
			this.formattedNames = formattedNames;
			this.ids = ids;
		}
	}

	@SuppressWarnings("unchecked")
	private KickoffScope resolveKickoffScope(MobileUserClaims user) {
		if (user == null || trimOrEmpty(user.getCompany()).isEmpty()) {
			return KickoffScope.unscoped();
		}
		String company = trimOrEmpty(user.getCompany());
		List<loginmaster> allUsers = currentSession().createQuery(
				"FROM loginmaster ORDER BY LOGINID ASC", loginmaster.class)
				.list();
		if (allUsers.isEmpty()) {
			return KickoffScope.unscoped();
		}
		List<loginmaster> companyUsers = new ArrayList<>();
		loginmaster activeActor = null;
		String username = trimOrEmpty(user.getUsername());
		for (loginmaster emp : allUsers) {
			if (company.equalsIgnoreCase(trimOrEmpty(emp.getCOMPANY()))) {
				companyUsers.add(emp);
				if (MobileReportingLine.isActive(emp)
						&& username.equalsIgnoreCase(trimOrEmpty(emp.getUSERNAME()))) {
					activeActor = emp;
				}
			}
		}
		if (companyUsers.isEmpty()) {
			return KickoffScope.unscoped();
		}
		if (activeActor == null) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "user_not_found",
					"Active employee account not found for the authenticated user");
		}
		DirectoryGraph graph = hierarchyResolver.buildGraph(company, companyUsers);
		List<MobileProjectApiState> projects = currentSession().createQuery(
				"FROM MobileProjectApiState WHERE LOWER(company) = LOWER(:company) ORDER BY projectSrNo ASC",
				MobileProjectApiState.class)
				.setParameter("company", company)
				.list();
		Map<Integer, Set<Integer>> assigneesByProject = loadAssigneesByProject(company);
		ScopeResult scopeResult = hierarchyResolver.resolveDirectoryScope(
				activeActor, graph, projects, assigneesByProject);
		return new KickoffScope(company, activeActor, graph, scopeResult, allUsers);
	}

	private static final class KickoffScope {
		final String company;
		final loginmaster activeActor;
		final DirectoryGraph graph;
		final ScopeResult scopeResult;
		final List<loginmaster> allDirectoryUsers;

		KickoffScope(
				String company,
				loginmaster activeActor,
				DirectoryGraph graph,
				ScopeResult scopeResult,
				List<loginmaster> allDirectoryUsers) {
			this.company = company;
			this.activeActor = activeActor;
			this.graph = graph;
			this.scopeResult = scopeResult;
			this.allDirectoryUsers = allDirectoryUsers;
		}

		static KickoffScope unscoped() {
			return new KickoffScope("", null, null, null, List.of());
		}

		ResolvedParticipants resolveAndAuthorizeParticipantList(
				String rawValue, String fieldName, boolean allowList) {
			String value = trimOrEmpty(rawValue);
			if (value.isEmpty() || "NA".equalsIgnoreCase(value) || activeActor == null) {
				return new ResolvedParticipants(value, List.of());
			}
			if (allowList && value.contains(",")) {
				String[] parts = value.split(",");
				List<String> resolvedNames = new ArrayList<>(parts.length);
				List<Integer> resolvedIds = new ArrayList<>(parts.length);
				for (String part : parts) {
					ResolvedParticipant single = resolveSingleParticipant(part, fieldName);
					if (!single.displayName.isEmpty() && !"NA".equalsIgnoreCase(single.displayName)) {
						resolvedNames.add(single.displayName);
						if (single.loginId != null) {
							resolvedIds.add(single.loginId);
						}
					}
				}
				return new ResolvedParticipants(
						resolvedNames.isEmpty() ? "NA" : String.join(", ", resolvedNames),
						resolvedIds);
			}
			ResolvedParticipant single = resolveSingleParticipant(value, fieldName);
			return new ResolvedParticipants(
					single.displayName,
					single.loginId == null ? List.of() : List.of(single.loginId));
		}

		private ResolvedParticipant resolveSingleParticipant(String rawValue, String fieldName) {
			String value = trimOrEmpty(rawValue);
			if (value.isEmpty() || "NA".equalsIgnoreCase(value)) {
				return new ResolvedParticipant(null, value);
			}
			Set<Integer> allowedIds = new LinkedHashSet<>(scopeResult.memberIds);
			allowedIds.addAll(scopeResult.contextualAncestorIds);

			if (value.matches("\\d+")) {
				int id = Integer.parseInt(value);
				loginmaster emp = graph.activeById.get(id);
				if (emp == null || !allowedIds.contains(id)) {
					throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
							fieldName + " employee ID is outside your authorized scope");
				}
				return new ResolvedParticipant(id, nonEmptyOrDefault(emp.getFULL_NAME(), trimOrEmpty(emp.getUSERNAME())));
			}

			List<loginmaster> companyMatches = new ArrayList<>();
			boolean matchedOtherCompany = false;
			for (loginmaster candidate : allDirectoryUsers) {
				if (value.equalsIgnoreCase(trimOrEmpty(candidate.getFULL_NAME()))
						|| value.equalsIgnoreCase(trimOrEmpty(candidate.getUSERNAME()))) {
					if (company.equalsIgnoreCase(trimOrEmpty(candidate.getCOMPANY()))) {
						if (MobileReportingLine.isActive(candidate)) {
							companyMatches.add(candidate);
						}
					} else {
						matchedOtherCompany = true;
					}
				}
			}
			if (companyMatches.isEmpty()) {
				if (matchedOtherCompany) {
					throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
							fieldName + " is outside the authenticated company scope");
				}
				return new ResolvedParticipant(null, value);
			}
			if (companyMatches.size() > 1) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "ambiguous_employee",
						fieldName + " matches multiple employees; submit an employee ID");
			}
			loginmaster match = companyMatches.get(0);
			if (allowedIds.contains(match.getLOGINID())) {
				return new ResolvedParticipant(
						match.getLOGINID(),
						nonEmptyOrDefault(match.getFULL_NAME(), trimOrEmpty(match.getUSERNAME())));
			}
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					fieldName + " is outside your authorized team scope");
		}

		boolean canViewKickoff(ProjectKickOfMeeting kom) {
			if (activeActor == null || "MD".equalsIgnoreCase(trimOrEmpty(activeActor.getROLE_TYPE()))) {
				return !matchesOnlyOtherCompany(kom);
			}
			if (matchesOnlyOtherCompany(kom)) {
				return false;
			}
			Set<Integer> allowedIds = new LinkedHashSet<>(scopeResult.memberIds);
			allowedIds.addAll(scopeResult.contextualAncestorIds);
			boolean hasCompanyUserMatch = false;
			for (String raw : new String[] {
					kom.getProjectHead(), kom.getSalesManager(),
					kom.getProductionManager(), kom.getPersonInMetting() }) {
				if (raw == null || raw.trim().isEmpty() || "NA".equalsIgnoreCase(raw.trim())) continue;
				for (String part : raw.split(",")) {
					String token = part.trim();
					if (token.isEmpty() || "NA".equalsIgnoreCase(token)) continue;
					for (loginmaster candidate : allDirectoryUsers) {
						if (!company.equalsIgnoreCase(trimOrEmpty(candidate.getCOMPANY()))) continue;
						if (token.equalsIgnoreCase(trimOrEmpty(candidate.getFULL_NAME()))
								|| token.equalsIgnoreCase(trimOrEmpty(candidate.getUSERNAME()))) {
							hasCompanyUserMatch = true;
							if (allowedIds.contains(candidate.getLOGINID())) {
								return true;
							}
						}
					}
				}
			}
			return !hasCompanyUserMatch;
		}

		private boolean matchesOnlyOtherCompany(ProjectKickOfMeeting kom) {
			boolean sawCompanyMatch = false;
			boolean sawOtherCompanyMatch = false;
			for (String raw : new String[] {
					kom.getProjectHead(), kom.getSalesManager(),
					kom.getProductionManager(), kom.getPersonInMetting() }) {
				if (raw == null || raw.trim().isEmpty() || "NA".equalsIgnoreCase(raw.trim())) continue;
				for (String part : raw.split(",")) {
					String token = part.trim();
					if (token.isEmpty() || "NA".equalsIgnoreCase(token)) continue;
					for (loginmaster candidate : allDirectoryUsers) {
						if (token.equalsIgnoreCase(trimOrEmpty(candidate.getFULL_NAME()))
								|| token.equalsIgnoreCase(trimOrEmpty(candidate.getUSERNAME()))) {
							if (company.equalsIgnoreCase(trimOrEmpty(candidate.getCOMPANY()))) {
								sawCompanyMatch = true;
							} else {
								sawOtherCompanyMatch = true;
							}
						}
					}
				}
			}
			return !sawCompanyMatch && sawOtherCompanyMatch;
		}
	}
}
