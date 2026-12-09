package com.velox.itsm.api;

import static com.velox.itsm.api.MobileAdminSupport.deletedId;
import static com.velox.itsm.api.MobileAdminSupport.nextId;
import static com.velox.itsm.api.MobileAdminSupport.optField;
import static com.velox.itsm.api.MobileAdminSupport.reqField;
import static com.velox.itsm.api.MobileAdminSupport.requireEntity;
import static com.velox.itsm.api.MobileApiResponses.nonEmptyOr;
import static com.velox.itsm.api.MobileApiResponses.trim;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.velox.itsm.model.ComplianceTask;
import com.velox.itsm.model.ComplianceUpload;
import com.velox.itsm.model.CustomizationTask;

/**
 * Customization tasks, Compliance sheet uploads, and RFP task lifecycles under /api/mobile/pms.
 */
@Service
@Transactional
public class MobilePmsDeliveryService {

	private static final DateTimeFormatter DATE_TIME_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
	private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

	private final SessionFactory sessionFactory;
	private final Path complianceUploadRoot;

	public MobilePmsDeliveryService(
			SessionFactory sessionFactory,
			@Value("${mobile.compliance-upload-dir:C:/SCM/ComplianceFileUpload}") String complianceUploadDir) {
		this.sessionFactory = sessionFactory;
		this.complianceUploadRoot = Paths.get(complianceUploadDir).toAbsolutePath().normalize();
	}

	// -----------------------------------------------------------------------
	// Customization Tasks
	// -----------------------------------------------------------------------

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listCustomizationTasks(
			String scope, String statusFilter, String customer, MobileUserClaims user) {
		String fullname = nonEmptyOr(user.getFullname(), user.getUsername());
		boolean privileged = isDeliveryManager(user);
		String normScope = trim(scope).toLowerCase(Locale.ROOT);

		StringBuilder hql = new StringBuilder("FROM CustomizationTask WHERE 1=1 ");
		if ("mine".equals(normScope)) {
			hql.append("AND DEVELOPER_NAME = :name ");
		} else if ("testing".equals(normScope)) {
			hql.append("AND STATUS IN ('Developed','Testing') ");
			if (!privileged) {
				hql.append("AND (TESTER_NAME = :name OR MANAGER_NAME = :name OR TEAM_LEADER = :name) ");
			}
		} else if ("ready".equals(normScope)) {
			hql.append("AND STATUS IN ('Tested','Ready to Deliver') ");
		} else if ("closed".equals(normScope)) {
			hql.append("AND STATUS IN ('Closed','Delivered') ");
		} else if (!privileged) {
			hql.append("AND (DEVELOPER_NAME = :name OR ASSIGNBY = :name OR TEAM_LEADER = :name "
					+ "OR MANAGER_NAME = :name OR TESTER_NAME = :name) ");
		}
		if (!trim(statusFilter).isEmpty()) {
			hql.append("AND STATUS = :status ");
		}
		if (!trim(customer).isEmpty()) {
			hql.append("AND CUSTOMERNAME = :customer ");
		}
		hql.append("ORDER BY SR_NO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (hql.indexOf(":name") >= 0) {
			query.setParameter("name", fullname);
		}
		if (!trim(statusFilter).isEmpty()) {
			query.setParameter("status", trim(statusFilter));
		}
		if (!trim(customer).isEmpty()) {
			query.setParameter("customer", trim(customer));
		}
		List<CustomizationTask> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (CustomizationTask row : rows) {
			out.add(toCustomizationMap(row));
		}
		return out;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getCustomizationTask(int id, MobileUserClaims user) {
		CustomizationTask task = requireEntity(currentSession(), CustomizationTask.class, id,
				"Customization task not found");
		requireCustomizationAccess(task, user);
		return toCustomizationMap(task);
	}

	public Map<String, Object> createCustomizationTask(Map<String, Object> body, MobileUserClaims user) {
		String fullname = nonEmptyOr(user.getFullname(), user.getUsername());
		int srNo = nextId(currentSession(), "CustomizationTask", "SR_NO");
		LocalDateTime now = LocalDateTime.now();

		CustomizationTask task = new CustomizationTask();
		task.setSR_NO(srNo);
		task.setTASKID(optField(body, "taskId", String.valueOf(srNo)));
		task.setCUSTOMERNAME(reqField(body, "customerName"));
		task.setPRODUCTSUIT(reqField(body, "productSuit"));
		task.setPRODUCTTOOL(reqField(body, "productTool"));
		task.setMODULE_NAME(reqField(body, "moduleName"));
		task.setEND_DATE(optField(body, "endDate", ""));
		task.setPRIORITY(optField(body, "priority", "Medium"));
		task.setDESCRIPTION(reqField(body, "description"));
		task.setEXPECTED_OUTPUT(optField(body, "expectedOutput", ""));
		task.setREMARK(optField(body, "remark", ""));
		task.setASSIGNBY(fullname);
		task.setSUBMITTED_DATE(now.format(DATE_TIME_FMT));
		task.setMANAGER_NAME(optField(body, "managerName", fullname));
		task.setTEAM_LEADER(optField(body, "teamLeader", "NA"));
		task.setDEVELOPER_NAME(optField(body, "developerName", "NA"));
		task.setSUPPORT_MANAGER_NAME(optField(body, "supportManager", "NA"));
		task.setSUPPORT_TEAM_LEADER(optField(body, "supportTeamLeader", "NA"));
		task.setSTATUS("NA".equalsIgnoreCase(task.getDEVELOPER_NAME()) ? "Yet to Assign" : "Assigned");
		if ("Assigned".equalsIgnoreCase(task.getSTATUS())) {
			task.setDEV_ASSIGNED_DATE(now.format(DATE_TIME_FMT));
		}
		currentSession().save(task);
		return toCustomizationMap(task);
	}

	public Map<String, Object> assignCustomizationTask(int id, Map<String, Object> body, MobileUserClaims user) {
		requireDeliveryManagerOrTl(user);
		CustomizationTask task = requireEntity(currentSession(), CustomizationTask.class, id,
				"Customization task not found");
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String tl = optField(body, "teamLeader", "");
		String dev = optField(body, "developerName", "");
		if (tl.isEmpty() && dev.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"teamLeader or developerName is required");
		}
		if (!tl.isEmpty()) {
			task.setTEAM_LEADER(tl);
			task.setTL_ASSIGNED_DATE(nowStr);
		}
		if (!dev.isEmpty()) {
			task.setDEVELOPER_NAME(dev);
			task.setDEV_ASSIGNED_DATE(nowStr);
			task.setASSIGNED_DATE(nowStr);
			task.setSTATUS("Assigned");
		}
		String endDate = optField(body, "endDate", "");
		if (!endDate.isEmpty()) {
			task.setEND_DATE(endDate);
		}
		String remark = optField(body, "remark", "");
		if (!remark.isEmpty()) {
			task.setREMARK(remark);
		}
		currentSession().update(task);
		return toCustomizationMap(task);
	}

	public Map<String, Object> updateCustomizationStatus(int id, Map<String, Object> body, MobileUserClaims user) {
		CustomizationTask task = requireEntity(currentSession(), CustomizationTask.class, id,
				"Customization task not found");
		requireCustomizationAccess(task, user);

		String status = optField(body, "status", "Developed");
		String tester = optField(body, "testerName", "");
		String fullname = nonEmptyOr(user.getFullname(), user.getUsername());
		if ("Self".equalsIgnoreCase(tester) || tester.isEmpty()) {
			tester = fullname;
		}
		task.setSTATUS(status);
		task.setDEVELOPED_DATE(LocalDateTime.now().format(DATE_TIME_FMT));
		task.setTESTER_NAME(tester);
		task.setTESTER_DESCRIPTION(optField(body, "testerDescription", ""));
		currentSession().update(task);
		return toCustomizationMap(task);
	}

	public Map<String, Object> testCustomizationTask(int id, Map<String, Object> body, MobileUserClaims user) {
		CustomizationTask task = requireEntity(currentSession(), CustomizationTask.class, id,
				"Customization task not found");
		requireCustomizationAccess(task, user);

		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		if ("pass".equals(decision) || "approve".equals(decision) || "tested".equals(decision)) {
			task.setSTATUS(optField(body, "status", "Tested"));
			task.setTESTED_DATE(nowStr);
			String notes = optField(body, "testerDescription", "");
			if (!notes.isEmpty()) {
				task.setTESTER_DESCRIPTION(notes);
			}
		} else if ("fail".equals(decision) || "reopen".equals(decision)) {
			String reason = reqField(body, "reason");
			task.setSTATUS("Reopen");
			task.setREOPEN_REASON(reason);
			task.setTASK_REOPEN_DATE(nowStr);
			task.setPREV_TESTER(task.getTESTER_NAME());
			task.setTESTED_FAILED_COUNT(incrementCount(task.getTESTED_FAILED_COUNT()));
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'pass' or 'fail'");
		}
		currentSession().update(task);
		return toCustomizationMap(task);
	}

	public Map<String, Object> deliverCustomizationTask(int id, Map<String, Object> body, MobileUserClaims user) {
		requireDeliveryManagerOrTl(user);
		CustomizationTask task = requireEntity(currentSession(), CustomizationTask.class, id,
				"Customization task not found");
		String targetStatus = optField(body, "status", "Ready to Deliver");
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		task.setSTATUS(targetStatus);
		if ("Closed".equalsIgnoreCase(targetStatus) || "Delivered".equalsIgnoreCase(targetStatus)) {
			task.setTASK_CLOSE_DATE(nowStr);
		} else {
			task.setREADY_TO_DELIVER_DATE(nowStr);
		}
		String patchUrl = optField(body, "patchUrl", "");
		if (!patchUrl.isEmpty()) {
			task.setPATCH_URL(patchUrl);
		}
		String remark = optField(body, "remark", "");
		if (!remark.isEmpty()) {
			task.setREMARK(remark);
		}
		currentSession().update(task);
		return toCustomizationMap(task);
	}

	// -----------------------------------------------------------------------
	// Compliance Uploads
	// -----------------------------------------------------------------------

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listComplianceUploads(String customer, String statusFilter) {
		StringBuilder hql = new StringBuilder("FROM ComplianceUpload WHERE 1=1 ");
		if (!trim(customer).isEmpty()) {
			hql.append("AND CUSTOMERNAME = :customer ");
		}
		if (!trim(statusFilter).isEmpty()) {
			hql.append("AND STATUS = :status ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!trim(customer).isEmpty()) {
			query.setParameter("customer", trim(customer));
		}
		if (!trim(statusFilter).isEmpty()) {
			query.setParameter("status", trim(statusFilter));
		}
		List<ComplianceUpload> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (ComplianceUpload row : rows) {
			out.add(toComplianceUploadMap(row));
		}
		return out;
	}

	public Map<String, Object> createComplianceUpload(Map<String, Object> body, MobileUserClaims user) {
		String productSuit = reqField(body, "productSuit");
		String productTool = reqField(body, "productTool");
		String customerName = reqField(body, "customerName");
		String refNo = reqField(body, "refNo");

		Query dup = currentSession().createQuery(
				"FROM ComplianceUpload WHERE PRODUCTSUIT = :suite AND PRODUCTTOOL = :tool "
						+ "AND CUSTOMERNAME = :customer AND REF_NO = :refNo");
		dup.setParameter("suite", productSuit);
		dup.setParameter("tool", productTool);
		dup.setParameter("customer", customerName);
		dup.setParameter("refNo", refNo);
		dup.setMaxResults(1);
		if (!dup.list().isEmpty()) {
			throw new MobileApiException(HttpStatus.CONFLICT, "duplicate_record",
					"Compliance record already exists for this reference number");
		}

		int srNo = nextId(currentSession(), "ComplianceUpload", "SR_NO");
		ComplianceUpload cu = new ComplianceUpload();
		cu.setSR_NO(srNo);
		cu.setPRODUCTSUIT(productSuit);
		cu.setPRODUCTTOOL(productTool);
		cu.setCUSTOMERNAME(customerName);
		cu.setREF_NO(refNo);
		cu.setDESCRIPTION(optField(body, "description", ""));
		cu.setSALES_MANAGER(optField(body, "salesManager", "NA"));
		cu.setMANAGER_NAME(optField(body, "managerName", nonEmptyOr(user.getFullname(), user.getUsername())));
		cu.setTEAM_LEADER(optField(body, "teamLeader", "NA"));
		cu.setF_HEAD(optField(body, "functionalHead", "NA"));
		cu.setAM_DM(optField(body, "amDm", "NA"));
		cu.setCOMPLIANCE_FILE(optField(body, "complianceFile", ""));
		cu.setASSIGNBY(nonEmptyOr(user.getFullname(), user.getUsername()));
		cu.setSUBMITTED_DATE(LocalDateTime.now().format(DATE_FMT));
		cu.setSTATUS("Yet to Assign");
		currentSession().save(cu);
		return toComplianceUploadMap(cu);
	}

	public Map<String, Object> uploadComplianceFile(int id, MultipartFile file) {
		ComplianceUpload cu = requireEntity(currentSession(), ComplianceUpload.class, id,
				"Compliance upload record not found");
		if (file == null || file.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_file", "Non-empty file is required");
		}
		String original = Paths.get(nonEmptyOr(file.getOriginalFilename(), "compliance.xlsx")).getFileName().toString();
		String sanitized = original.replaceAll("[^a-zA-Z0-9._-]", "_");
		String storedName = "comp-" + id + "-" + System.currentTimeMillis() + "-" + sanitized;
		try {
			Files.createDirectories(complianceUploadRoot);
			Path destination = complianceUploadRoot.resolve(storedName).normalize();
			if (!destination.startsWith(complianceUploadRoot)) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_filename", "Invalid file path");
			}
			Files.copy(file.getInputStream(), destination, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException ex) {
			throw new MobileApiException(HttpStatus.INTERNAL_SERVER_ERROR, "file_storage_error",
					"Unable to store compliance file");
		}
		cu.setCOMPLIANCE_FILE(storedName);
		currentSession().update(cu);
		return toComplianceUploadMap(cu);
	}

	@Transactional(readOnly = true)
	public MobileDocumentService.MobileFileResource downloadComplianceFile(int id) {
		ComplianceUpload cu = requireEntity(currentSession(), ComplianceUpload.class, id,
				"Compliance upload record not found");
		String filename = trim(cu.getCOMPLIANCE_FILE());
		if (filename.isEmpty() || "NA".equalsIgnoreCase(filename)) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "file_not_found",
					"No file uploaded for this compliance entry");
		}
		Path filePath = complianceUploadRoot.resolve(Paths.get(filename).getFileName().toString()).normalize();
		if (!filePath.startsWith(complianceUploadRoot) || !Files.isRegularFile(filePath)) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "file_not_found",
					"Compliance file is missing from storage");
		}
		try {
			long len = Files.size(filePath);
			InputStreamResource res = new InputStreamResource(Files.newInputStream(filePath));
			return new MobileDocumentService.MobileFileResource(filePath.getFileName().toString(), len, res);
		} catch (IOException ex) {
			throw new MobileApiException(HttpStatus.INTERNAL_SERVER_ERROR, "file_read_error",
					"Unable to read compliance file");
		}
	}

	public Map<String, Object> deleteComplianceUpload(int id, MobileUserClaims user) {
		requireDeliveryManagerOrTl(user);
		ComplianceUpload cu = requireEntity(currentSession(), ComplianceUpload.class, id,
				"Compliance upload record not found");
		currentSession().delete(cu);
		return deletedId(id);
	}

	// -----------------------------------------------------------------------
	// RFP Tasks (ComplianceTask)
	// -----------------------------------------------------------------------

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listRfpTasks(
			String scope, String statusFilter, String customer, MobileUserClaims user) {
		String fullname = nonEmptyOr(user.getFullname(), user.getUsername());
		boolean privileged = isDeliveryManager(user);
		String normScope = trim(scope).toLowerCase(Locale.ROOT);

		StringBuilder hql = new StringBuilder("FROM ComplianceTask WHERE 1=1 ");
		if ("mine".equals(normScope)) {
			hql.append("AND DEVELOPER_NAME = :name ");
		} else if ("testing".equals(normScope)) {
			hql.append("AND STATUS IN ('Developed','Testing') ");
			if (!privileged) {
				hql.append("AND (TESTER_NAME = :name OR MANAGER_NAME = :name OR TEAM_LEADER = :name) ");
			}
		} else if ("ready".equals(normScope)) {
			hql.append("AND STATUS IN ('Tested','Ready to Deliver') ");
		} else if ("closed".equals(normScope)) {
			hql.append("AND STATUS IN ('Closed','Delivered') ");
		} else if ("date-requests".equals(normScope)) {
			hql.append("AND REVISE_DATE_STATUS = 'Pending for approval' ");
		} else if (!privileged) {
			hql.append("AND (DEVELOPER_NAME = :name OR ASSIGNBY = :name OR TEAM_LEADER = :name "
					+ "OR MANAGER_NAME = :name OR TESTER_NAME = :name OR F_HEAD = :name OR AM_DM = :name) ");
		}
		if (!trim(statusFilter).isEmpty()) {
			hql.append("AND STATUS = :status ");
		}
		if (!trim(customer).isEmpty()) {
			hql.append("AND CUSTOMERNAME = :customer ");
		}
		hql.append("ORDER BY SR_NO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (hql.indexOf(":name") >= 0) {
			query.setParameter("name", fullname);
		}
		if (!trim(statusFilter).isEmpty()) {
			query.setParameter("status", trim(statusFilter));
		}
		if (!trim(customer).isEmpty()) {
			query.setParameter("customer", trim(customer));
		}
		List<ComplianceTask> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (ComplianceTask row : rows) {
			out.add(toRfpTaskMap(row));
		}
		return out;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getRfpTask(int id, MobileUserClaims user) {
		ComplianceTask task = requireEntity(currentSession(), ComplianceTask.class, id, "RFP task not found");
		requireRfpAccess(task, user);
		return toRfpTaskMap(task);
	}

	public Map<String, Object> createRfpTask(Map<String, Object> body, MobileUserClaims user) {
		String fullname = nonEmptyOr(user.getFullname(), user.getUsername());
		int srNo = nextId(currentSession(), "ComplianceTask", "SR_NO");
		LocalDateTime now = LocalDateTime.now();

		ComplianceTask task = new ComplianceTask();
		task.setSR_NO(srNo);
		task.setTASKID(optField(body, "taskId", "RFP-" + srNo));
		task.setREF_NO(optField(body, "refNo", "NA"));
		task.setCUSTOMERNAME(reqField(body, "customerName"));
		task.setPRODUCTSUIT(reqField(body, "productSuit"));
		task.setPRODUCTTOOL(reqField(body, "productTool"));
		task.setMODULE_NAME(reqField(body, "moduleName"));
		task.setSUB_MODULE_1(optField(body, "subModule1", "NA"));
		task.setSUB_MODULE_2(optField(body, "subModule2", "NA"));
		task.setPRIORITY(optField(body, "priority", "Medium"));
		task.setDESCRIPTION(reqField(body, "description"));
		task.setREMARK(optField(body, "remark", ""));
		task.setASSIGNBY(fullname);
		task.setTASK_ASSIGNBY(fullname);
		task.setSUBMITTED_DATE(now.format(DATE_TIME_FMT));
		task.setMANAGER_NAME(optField(body, "managerName", fullname));
		task.setTEAM_LEADER(optField(body, "teamLeader", "NA"));
		task.setDEVELOPER_NAME(optField(body, "developerName", "NA"));
		task.setF_HEAD(optField(body, "functionalHead", "NA"));
		task.setAM_DM(optField(body, "amDm", "NA"));
		task.setSOL_ID(optField(body, "solutionId", "NA"));
		task.setSTATUS("NA".equalsIgnoreCase(task.getDEVELOPER_NAME()) ? "Yet to Assign" : "Assigned");
		if ("Assigned".equalsIgnoreCase(task.getSTATUS())) {
			task.setDEV_ASSIGNED_DATE(now.format(DATE_TIME_FMT));
		}
		currentSession().save(task);
		return toRfpTaskMap(task);
	}

	public Map<String, Object> assignRfpTask(int id, Map<String, Object> body, MobileUserClaims user) {
		requireDeliveryManagerOrTl(user);
		ComplianceTask task = requireEntity(currentSession(), ComplianceTask.class, id, "RFP task not found");
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		String tl = optField(body, "teamLeader", "");
		String dev = optField(body, "developerName", "");
		if (tl.isEmpty() && dev.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"teamLeader or developerName is required");
		}
		if (!tl.isEmpty()) {
			task.setTEAM_LEADER(tl);
			task.setTL_ASSIGNED_DATE(nowStr);
		}
		if (!dev.isEmpty()) {
			task.setDEVELOPER_NAME(dev);
			task.setDEV_ASSIGNED_DATE(nowStr);
			task.setASSIGNED_DATE(nowStr);
			task.setSTATUS("Assigned");
		}
		task.setTASK_ASSIGNBY(nonEmptyOr(user.getFullname(), user.getUsername()));
		currentSession().update(task);
		return toRfpTaskMap(task);
	}

	public Map<String, Object> updateRfpStatus(int id, Map<String, Object> body, MobileUserClaims user) {
		ComplianceTask task = requireEntity(currentSession(), ComplianceTask.class, id, "RFP task not found");
		requireRfpAccess(task, user);

		String status = optField(body, "status", "Developed");
		String tester = optField(body, "testerName", "");
		String fullname = nonEmptyOr(user.getFullname(), user.getUsername());
		if ("Self".equalsIgnoreCase(tester) || tester.isEmpty()) {
			tester = fullname;
		}
		task.setSTATUS(status);
		task.setDEVELOPED_DATE(LocalDateTime.now().format(DATE_TIME_FMT));
		task.setTESTER_NAME(tester);
		task.setTESTER_DESCRIPTION(optField(body, "testerDescription", ""));
		currentSession().update(task);
		return toRfpTaskMap(task);
	}

	public Map<String, Object> testRfpTask(int id, Map<String, Object> body, MobileUserClaims user) {
		ComplianceTask task = requireEntity(currentSession(), ComplianceTask.class, id, "RFP task not found");
		requireRfpAccess(task, user);

		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		if ("pass".equals(decision) || "approve".equals(decision) || "tested".equals(decision)) {
			task.setSTATUS(optField(body, "status", "Tested"));
			task.setTESTED_DATE(nowStr);
			String notes = optField(body, "testedDescription", optField(body, "testerDescription", ""));
			if (!notes.isEmpty()) {
				task.setTESTED_DESCRIPTION(notes);
			}
		} else if ("fail".equals(decision) || "reopen".equals(decision)) {
			String reason = reqField(body, "reason");
			task.setSTATUS("Reopen");
			task.setTEST_FAIL_REASON(reason);
			task.setREOPEN_REASON(reason);
			task.setTASK_REOPEN_DATE(nowStr);
			task.setPREV_TESTER(task.getTESTER_NAME());
			task.setTESTED_FAILED_COUNT(incrementCount(task.getTESTED_FAILED_COUNT()));
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'pass' or 'fail'");
		}
		currentSession().update(task);
		return toRfpTaskMap(task);
	}

	public Map<String, Object> deliverRfpTask(int id, Map<String, Object> body, MobileUserClaims user) {
		requireDeliveryManagerOrTl(user);
		ComplianceTask task = requireEntity(currentSession(), ComplianceTask.class, id, "RFP task not found");
		String targetStatus = optField(body, "status", "Ready to Deliver");
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);
		task.setSTATUS(targetStatus);
		if ("Closed".equalsIgnoreCase(targetStatus) || "Delivered".equalsIgnoreCase(targetStatus)) {
			task.setTASK_CLOSE_DATE(nowStr);
		} else {
			task.setREADY_TO_DELIVER_DATE(nowStr);
		}
		String patchUrl = optField(body, "patchUrl", "");
		if (!patchUrl.isEmpty()) {
			task.setPATCH_URL(patchUrl);
		}
		currentSession().update(task);
		return toRfpTaskMap(task);
	}

	public Map<String, Object> reviseRfpDate(int id, Map<String, Object> body, MobileUserClaims user) {
		ComplianceTask task = requireEntity(currentSession(), ComplianceTask.class, id, "RFP task not found");
		requireRfpAccess(task, user);
		task.setREVISED_DATE(reqField(body, "revisedDate"));
		task.setREVISED_DATE_REASON(reqField(body, "reason"));
		task.setREVISED_DATE_COUNT(incrementCount(task.getREVISED_DATE_COUNT()));
		task.setREVISE_DATE_STATUS("Pending for approval");
		currentSession().update(task);
		return toRfpTaskMap(task);
	}

	public Map<String, Object> approveRfpDate(int id, Map<String, Object> body, MobileUserClaims user) {
		requireDeliveryManagerOrTl(user);
		ComplianceTask task = requireEntity(currentSession(), ComplianceTask.class, id, "RFP task not found");
		String decision = optField(body, "decision", "approve").toLowerCase(Locale.ROOT);
		if ("approve".equals(decision)) {
			task.setREVISE_DATE_STATUS("Date Approved");
			task.setDATE_APPROVED_BY(nonEmptyOr(user.getFullname(), user.getUsername()));
		} else if ("reject".equals(decision)) {
			task.setREVISE_DATE_STATUS("Date Rejected");
			task.setDATE_APPROVED_BY(nonEmptyOr(user.getFullname(), user.getUsername()));
			String reason = optField(body, "reason", "");
			if (!reason.isEmpty()) {
				task.setREVISED_DATE_REASON(reason);
			}
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(task);
		return toRfpTaskMap(task);
	}

	public Map<String, Object> saveRfpDelayReason(int id, Map<String, Object> body, MobileUserClaims user) {
		ComplianceTask task = requireEntity(currentSession(), ComplianceTask.class, id, "RFP task not found");
		requireRfpAccess(task, user);
		task.setDELAY_REASON(reqField(body, "delayReason"));
		task.setDELAY_REASON_BY(nonEmptyOr(user.getFullname(), user.getUsername()));
		currentSession().update(task);
		return toRfpTaskMap(task);
	}

	// -----------------------------------------------------------------------
	// Helpers & Mappers
	// -----------------------------------------------------------------------

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	private static boolean isDeliveryManager(MobileUserClaims user) {
		String role = trim(user.getRole());
		return "Admin".equalsIgnoreCase(role)
				|| "MD".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role)
				|| "Implementor".equalsIgnoreCase(role)
				|| "Support_Manager".equalsIgnoreCase(role);
	}

	private static void requireDeliveryManagerOrTl(MobileUserClaims user) {
		String role = trim(user.getRole());
		boolean allowed = isDeliveryManager(user)
				|| "Support".equalsIgnoreCase(role)
				|| "Developer".equalsIgnoreCase(role)
				|| "Team_Leader".equalsIgnoreCase(role);
		if (!allowed) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Your role is not authorized to manage delivery tasks");
		}
	}

	private static void requireCustomizationAccess(CustomizationTask task, MobileUserClaims user) {
		if (isDeliveryManager(user)) {
			return;
		}
		String fullname = nonEmptyOr(user.getFullname(), user.getUsername());
		boolean linked = fullname.equals(task.getDEVELOPER_NAME())
				|| fullname.equals(task.getASSIGNBY())
				|| fullname.equals(task.getTEAM_LEADER())
				|| fullname.equals(task.getMANAGER_NAME())
				|| fullname.equals(task.getTESTER_NAME())
				|| fullname.equals(task.getSUPPORT_TEAM_LEADER())
				|| fullname.equals(task.getSUPPORT_MANAGER_NAME());
		if (!linked) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have access to this customization task");
		}
	}

	private static void requireRfpAccess(ComplianceTask task, MobileUserClaims user) {
		if (isDeliveryManager(user)) {
			return;
		}
		String fullname = nonEmptyOr(user.getFullname(), user.getUsername());
		boolean linked = fullname.equals(task.getDEVELOPER_NAME())
				|| fullname.equals(task.getASSIGNBY())
				|| fullname.equals(task.getTEAM_LEADER())
				|| fullname.equals(task.getMANAGER_NAME())
				|| fullname.equals(task.getTESTER_NAME())
				|| fullname.equals(task.getF_HEAD())
				|| fullname.equals(task.getAM_DM());
		if (!linked) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have access to this RFP task");
		}
	}

	private static String incrementCount(String existing) {
		int val = 0;
		if (!trim(existing).isEmpty()) {
			try {
				val = Integer.parseInt(trim(existing));
			} catch (NumberFormatException ignored) {
				val = 0;
			}
		}
		return String.valueOf(val + 1);
	}

	private static Map<String, Object> toCustomizationMap(CustomizationTask row) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", row.getSR_NO());
		map.put("taskId", nonEmptyOr(row.getTASKID(), String.valueOf(row.getSR_NO())));
		map.put("customerName", nonEmptyOr(row.getCUSTOMERNAME(), "NA"));
		map.put("productSuit", nonEmptyOr(row.getPRODUCTSUIT(), "NA"));
		map.put("productTool", nonEmptyOr(row.getPRODUCTTOOL(), "NA"));
		map.put("moduleName", nonEmptyOr(row.getMODULE_NAME(), "NA"));
		map.put("description", nonEmptyOr(row.getDESCRIPTION(), ""));
		map.put("expectedOutput", nonEmptyOr(row.getEXPECTED_OUTPUT(), ""));
		map.put("priority", nonEmptyOr(row.getPRIORITY(), "Medium"));
		map.put("status", nonEmptyOr(row.getSTATUS(), "NA"));
		map.put("managerName", nonEmptyOr(row.getMANAGER_NAME(), "NA"));
		map.put("teamLeader", nonEmptyOr(row.getTEAM_LEADER(), "NA"));
		map.put("developerName", nonEmptyOr(row.getDEVELOPER_NAME(), "NA"));
		map.put("testerName", nonEmptyOr(row.getTESTER_NAME(), "NA"));
		map.put("assignedBy", nonEmptyOr(row.getASSIGNBY(), "NA"));
		map.put("endDate", nonEmptyOr(row.getEND_DATE(), ""));
		map.put("submittedDate", nonEmptyOr(row.getSUBMITTED_DATE(), ""));
		map.put("developedDate", nonEmptyOr(row.getDEVELOPED_DATE(), ""));
		map.put("testedDate", nonEmptyOr(row.getTESTED_DATE(), ""));
		map.put("readyToDeliverDate", nonEmptyOr(row.getREADY_TO_DELIVER_DATE(), ""));
		map.put("taskCloseDate", nonEmptyOr(row.getTASK_CLOSE_DATE(), ""));
		map.put("patchUrl", nonEmptyOr(row.getPATCH_URL(), ""));
		map.put("reopenReason", nonEmptyOr(row.getREOPEN_REASON(), ""));
		map.put("testedFailedCount", nonEmptyOr(row.getTESTED_FAILED_COUNT(), "0"));
		map.put("remark", nonEmptyOr(row.getREMARK(), ""));
		return map;
	}

	private static Map<String, Object> toComplianceUploadMap(ComplianceUpload cu) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", cu.getSR_NO());
		map.put("refNo", nonEmptyOr(cu.getREF_NO(), "NA"));
		map.put("customerName", nonEmptyOr(cu.getCUSTOMERNAME(), "NA"));
		map.put("productSuit", nonEmptyOr(cu.getPRODUCTSUIT(), "NA"));
		map.put("productTool", nonEmptyOr(cu.getPRODUCTTOOL(), "NA"));
		map.put("description", nonEmptyOr(cu.getDESCRIPTION(), ""));
		map.put("complianceFile", nonEmptyOr(cu.getCOMPLIANCE_FILE(), ""));
		map.put("status", nonEmptyOr(cu.getSTATUS(), "NA"));
		map.put("managerName", nonEmptyOr(cu.getMANAGER_NAME(), "NA"));
		map.put("teamLeader", nonEmptyOr(cu.getTEAM_LEADER(), "NA"));
		map.put("salesManager", nonEmptyOr(cu.getSALES_MANAGER(), "NA"));
		map.put("functionalHead", nonEmptyOr(cu.getF_HEAD(), "NA"));
		map.put("amDm", nonEmptyOr(cu.getAM_DM(), "NA"));
		map.put("assignedBy", nonEmptyOr(cu.getASSIGNBY(), "NA"));
		map.put("submittedDate", nonEmptyOr(cu.getSUBMITTED_DATE(), ""));
		return map;
	}

	private static Map<String, Object> toRfpTaskMap(ComplianceTask row) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", row.getSR_NO());
		map.put("taskId", nonEmptyOr(row.getTASKID(), "RFP-" + row.getSR_NO()));
		map.put("refNo", nonEmptyOr(row.getREF_NO(), "NA"));
		map.put("customerName", nonEmptyOr(row.getCUSTOMERNAME(), "NA"));
		map.put("productSuit", nonEmptyOr(row.getPRODUCTSUIT(), "NA"));
		map.put("productTool", nonEmptyOr(row.getPRODUCTTOOL(), "NA"));
		map.put("moduleName", nonEmptyOr(row.getMODULE_NAME(), "NA"));
		map.put("subModule1", nonEmptyOr(row.getSUB_MODULE_1(), ""));
		map.put("subModule2", nonEmptyOr(row.getSUB_MODULE_2(), ""));
		map.put("description", nonEmptyOr(row.getDESCRIPTION(), ""));
		map.put("priority", nonEmptyOr(row.getPRIORITY(), "Medium"));
		map.put("status", nonEmptyOr(row.getSTATUS(), "NA"));
		map.put("managerName", nonEmptyOr(row.getMANAGER_NAME(), "NA"));
		map.put("teamLeader", nonEmptyOr(row.getTEAM_LEADER(), "NA"));
		map.put("developerName", nonEmptyOr(row.getDEVELOPER_NAME(), "NA"));
		map.put("testerName", nonEmptyOr(row.getTESTER_NAME(), "NA"));
		map.put("functionalHead", nonEmptyOr(row.getF_HEAD(), "NA"));
		map.put("amDm", nonEmptyOr(row.getAM_DM(), "NA"));
		map.put("solutionId", nonEmptyOr(row.getSOL_ID(), "NA"));
		map.put("submittedDate", nonEmptyOr(row.getSUBMITTED_DATE(), ""));
		map.put("developedDate", nonEmptyOr(row.getDEVELOPED_DATE(), ""));
		map.put("testedDate", nonEmptyOr(row.getTESTED_DATE(), ""));
		map.put("patchUrl", nonEmptyOr(row.getPATCH_URL(), ""));
		map.put("revisedDate", nonEmptyOr(row.getREVISED_DATE(), ""));
		map.put("reviseDateStatus", nonEmptyOr(row.getREVISE_DATE_STATUS(), ""));
		map.put("revisedDateReason", nonEmptyOr(row.getREVISED_DATE_REASON(), ""));
		map.put("delayReason", nonEmptyOr(row.getDELAY_REASON(), ""));
		map.put("delayReasonBy", nonEmptyOr(row.getDELAY_REASON_BY(), ""));
		return map;
	}
}
