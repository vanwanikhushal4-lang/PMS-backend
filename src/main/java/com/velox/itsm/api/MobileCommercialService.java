package com.velox.itsm.api;

import static com.velox.itsm.api.MobileAdminSupport.nextId;
import static com.velox.itsm.api.MobileAdminSupport.optField;
import static com.velox.itsm.api.MobileAdminSupport.reqField;
import static com.velox.itsm.api.MobileAdminSupport.requireEntity;
import static com.velox.itsm.api.MobileApiResponses.nonEmptyOr;
import static com.velox.itsm.api.MobileApiResponses.trim;
import static com.velox.itsm.api.MobileSalesProposalService.requireRole;
import static com.velox.itsm.api.MobileSalesProposalService.requireSalesAccess;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.velox.itsm.model.RegistrationMaster;
import com.velox.itsm.model.VELOX_LICENSE;

/**
 * Commercial licenses (VELOX_LICENSE) and Vendor/Client registration onboarding (RegistrationMaster).
 */
@Service
@Transactional
public class MobileCommercialService {

	private static final DateTimeFormatter DATE_TIME_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
	private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

	private final SessionFactory sessionFactory;
	private final Path uploadRoot;

	public MobileCommercialService(
			SessionFactory sessionFactory,
			@Value("${mobile.upload-dir:C:/SCM}") String uploadDir) {
		this.sessionFactory = sessionFactory;
		this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
	}

	// -----------------------------------------------------------------------
	// Commercial Licenses (VELOX_LICENSE)
	// -----------------------------------------------------------------------

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listLicenses(
			String scope, String clientName, MobileUserClaims user) {
		requireSalesAccess(user);
		String normScope = trim(scope).toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		StringBuilder hql = new StringBuilder("FROM VELOX_LICENSE WHERE 1=1 ");
		if ("mine".equals(normScope)) {
			hql.append("AND MAKER = :actor ");
		} else if ("sm-pending".equals(normScope)) {
			hql.append("AND VL_STATUS = 'Sent For SM Approval' ");
		} else if ("bh-pending".equals(normScope)) {
			hql.append("AND VL_STATUS = 'SM Approved' ");
		} else if ("approved".equals(normScope)) {
			hql.append("AND VL_STATUS IN ('Approved By BH','Approved By MD') ");
		} else if ("rejected".equals(normScope)) {
			hql.append("AND VL_STATUS IN ('Rejected By SM','Rejected By BH','Rejected By MD') ");
		}
		if (!trim(clientName).isEmpty()) {
			hql.append("AND CLIENTNAME = :client ");
		}
		hql.append("ORDER BY SR_NO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (hql.indexOf(":actor") >= 0) {
			query.setParameter("actor", actor);
		}
		if (!trim(clientName).isEmpty()) {
			query.setParameter("client", trim(clientName));
		}
		List<VELOX_LICENSE> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (VELOX_LICENSE row : rows) {
			out.add(toLicenseMap(row));
		}
		return out;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getLicense(int id, MobileUserClaims user) {
		requireSalesAccess(user);
		VELOX_LICENSE lic = requireEntity(currentSession(), VELOX_LICENSE.class, id, "License record not found");
		return toLicenseMap(lic);
	}

	public Map<String, Object> createLicense(Map<String, Object> body, MobileUserClaims user) {
		requireSalesAccess(user);
		int srNo = nextId(currentSession(), "VELOX_LICENSE", "SR_NO");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		VELOX_LICENSE lic = new VELOX_LICENSE();
		lic.setSR_NO(srNo);
		lic.setVP_ID(optField(body, "vpId", "LIC-" + srNo));
		lic.setCLIENTNAME(reqField(body, "clientName"));
		lic.setENDCUSTOMERNAME(optField(body, "endCustomerName", lic.getCLIENTNAME()));
		lic.setENDCUSTOMEREMAIL(optField(body, "endCustomerEmail", "NA"));
		lic.setPONUMBER(reqField(body, "poNumber"));
		lic.setPODATE(optField(body, "poDate", LocalDate.now().format(DATE_FMT)));
		lic.setPO_ID(optField(body, "poId", "NA"));
		lic.setSPPLIERNAMELICENSE(optField(body, "supplierName", "Velox"));
		lic.setPRODUCT_DETAILS(optField(body, "productDetails", ""));
		lic.setENVIRONMENTKEYNO(optField(body, "environmentKeyNo", "NA"));
		lic.setCLIENTADDRESS(optField(body, "clientAddress", ""));
		lic.setOEMADDRESS(optField(body, "oemAddress", ""));
		lic.setLICENSEFORNAME(optField(body, "licenseForName", lic.getENDCUSTOMERNAME()));
		lic.setDistributor(optField(body, "distributor", "NA"));
		lic.setPartner1(optField(body, "partner1", "NA"));
		lic.setPartner2(optField(body, "partner2", "NA"));
		lic.setLICENSE_STATUS("Pending");
		lic.setCMSTATUS("Pending");
		lic.setPayment_status(optField(body, "paymentStatus", "Pending"));
		lic.setVL_STATUS("Sent For SM Approval");
		lic.setMAKER(actor);
		lic.setRaiseDate(nowStr);
		currentSession().save(lic);
		return toLicenseMap(lic);
	}

	public Map<String, Object> smReviewLicense(int id, Map<String, Object> body, MobileUserClaims user) {
		requireRole(user, "Sales_Manager", "Admin");
		VELOX_LICENSE lic = requireEntity(currentSession(), VELOX_LICENSE.class, id, "License record not found");
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		if ("approve".equals(decision)) {
			lic.setVL_STATUS("SM Approved");
			lic.setCHECKER(actor);
			lic.setCheckedBy(actor);
			lic.setCheckedDate(nowStr);
			lic.setSMNote(optField(body, "note", ""));
		} else if ("reject".equals(decision)) {
			lic.setVL_STATUS("Rejected By SM");
			lic.setCHECKER(actor);
			lic.setRejectedSMDate(nowStr);
			lic.setSMRejectedReason(reqField(body, "reason"));
			lic.setSMNote(optField(body, "note", ""));
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(lic);
		return toLicenseMap(lic);
	}

	public Map<String, Object> bhReviewLicense(int id, Map<String, Object> body, MobileUserClaims user) {
		requireRole(user, "Business_Head", "MD", "Admin", "Head_Projects");
		VELOX_LICENSE lic = requireEntity(currentSession(), VELOX_LICENSE.class, id, "License record not found");
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		if ("approve".equals(decision)) {
			lic.setVL_STATUS("Approved By BH");
			lic.setAUTHORIZER(actor);
			lic.setAuthorizedBy(actor);
			lic.setAuthorizedDate(nowStr);
			lic.setBHNote(optField(body, "note", ""));
			lic.setMDNote(optField(body, "mdNote", ""));
		} else if ("reject".equals(decision)) {
			lic.setVL_STATUS("Rejected By BH");
			lic.setAUTHORIZER(actor);
			lic.setRejectedMDDate(nowStr);
			lic.setMDRejectedReason(reqField(body, "reason"));
			lic.setBHNote(optField(body, "note", ""));
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(lic);
		return toLicenseMap(lic);
	}

	public Map<String, Object> updateLicensePayment(int id, Map<String, Object> body, MobileUserClaims user) {
		requireRole(user, "Collection_Manager", "Finance", "Sales_Manager", "MD", "Admin");
		VELOX_LICENSE lic = requireEntity(currentSession(), VELOX_LICENSE.class, id, "License record not found");
		if (body != null) {
			if (body.get("paymentStatus") != null) {
				lic.setPayment_status(optField(body, "paymentStatus", lic.getPayment_status()));
			}
			if (body.get("cmStatus") != null) {
				lic.setCMSTATUS(optField(body, "cmStatus", lic.getCMSTATUS()));
			}
			if (body.get("licenseStatus") != null) {
				lic.setLICENSE_STATUS(optField(body, "licenseStatus", lic.getLICENSE_STATUS()));
			}
		}
		currentSession().update(lic);
		return toLicenseMap(lic);
	}

	// -----------------------------------------------------------------------
	// Registrations (RegistrationMaster)
	// -----------------------------------------------------------------------

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listRegistrations(
			String statusFilter, String category, MobileUserClaims user) {
		requireSalesAccess(user);
		StringBuilder hql = new StringBuilder("FROM RegistrationMaster WHERE 1=1 ");
		if (!trim(statusFilter).isEmpty()) {
			hql.append("AND STATUS = :status ");
		}
		if (!trim(category).isEmpty()) {
			hql.append("AND CATEGORY_TYPE = :cat ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!trim(statusFilter).isEmpty()) {
			query.setParameter("status", trim(statusFilter));
		}
		if (!trim(category).isEmpty()) {
			query.setParameter("cat", trim(category));
		}
		List<RegistrationMaster> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (RegistrationMaster row : rows) {
			out.add(toRegistrationMap(row));
		}
		return out;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getRegistration(int id, MobileUserClaims user) {
		requireSalesAccess(user);
		RegistrationMaster reg = requireEntity(currentSession(), RegistrationMaster.class, id,
				"Registration record not found");
		return toRegistrationMap(reg);
	}

	public Map<String, Object> createRegistration(Map<String, Object> body, MobileUserClaims user) {
		requireSalesAccess(user);
		int srNo = nextId(currentSession(), "RegistrationMaster", "SR_NO");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		RegistrationMaster reg = new RegistrationMaster();
		reg.setSR_NO(srNo);
		reg.setRF_id(optField(body, "rfId", "RF-" + srNo));
		reg.setCOMPANY_NAME(reqField(body, "companyName"));
		reg.setREGISTRATION_NO(optField(body, "registrationNo", "NA"));
		reg.setADDRESS(optField(body, "address", ""));
		reg.setCONTACT_PERSON_NAME(reqField(body, "contactPersonName"));
		reg.setMOBILE_NO(optField(body, "mobileNo", "NA"));
		reg.setEMAIL_ID_OFFICE(optField(body, "officeEmail", "NA"));
		reg.setEMAIL_ID_CONTACT_PERSON(optField(body, "contactEmail", "NA"));
		reg.setCITY(optField(body, "city", ""));
		reg.setSTATE(optField(body, "state", ""));
		reg.setCOUNTRY(optField(body, "country", "India"));
		reg.setPAN_NO(optField(body, "panNo", "NA"));
		reg.setGSTIN(optField(body, "gstin", "NA"));
		reg.setCATEGORY_TYPE(optField(body, "categoryType", "Partner"));
		reg.setCustomer_Name(optField(body, "customerName", reg.getCOMPANY_NAME()));
		reg.setEnd_Customer(optField(body, "endCustomer", reg.getCOMPANY_NAME()));
		reg.setSalesManager(optField(body, "salesManager", actor));
		reg.setSTATUS("Pending");
		reg.setSubmittedBy(actor);
		reg.setSubmittedDate(nowStr);
		reg.setCompany_MD(nonEmptyOr(user.getCompany(), "Velox"));
		currentSession().save(reg);
		return toRegistrationMap(reg);
	}

	public Map<String, Object> reviewRegistration(int id, Map<String, Object> body, MobileUserClaims user) {
		requireRole(user, "Collection_Manager", "Sales_Manager", "MD", "Admin");
		RegistrationMaster reg = requireEntity(currentSession(), RegistrationMaster.class, id,
				"Registration record not found");
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		if ("approve".equals(decision)) {
			reg.setSTATUS("Approved");
			reg.setApprovedBy(actor);
			reg.setApprovedDate(nowStr);
			reg.setAUTHORIZER(actor);
		} else if ("reject".equals(decision)) {
			reg.setSTATUS("Rejected");
			reg.setRejectedBy(actor);
			reg.setRejectedDate(nowStr);
			reg.setRejectNoteAM(reqField(body, "reason"));
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(reg);
		return toRegistrationMap(reg);
	}

	public Map<String, Object> uploadRegistrationFile(
			int id, String slot, MultipartFile file, MobileUserClaims user) {
		requireSalesAccess(user);
		RegistrationMaster reg = requireEntity(currentSession(), RegistrationMaster.class, id,
				"Registration record not found");
		String normSlot = trim(slot).toLowerCase(Locale.ROOT);
		if (normSlot.isEmpty()) {
			normSlot = "pan";
		}
		String stored = storeFile(file, "reg-" + id + "-" + normSlot);
		switch (normSlot) {
			case "pan":
				reg.setPAN_CARD_FILE(stored);
				break;
			case "gst":
				reg.setGST_CERTIFICATE(stored);
				break;
			case "msmed":
				reg.setMSMED_FILE(stored);
				break;
			case "cancelledcheque":
				reg.setCANCLE_CHECKED_FILE(stored);
				break;
			case "incorporation":
				reg.setINCORPORATION_CERTIFICATE(stored);
				break;
			case "balancesheet":
				reg.setLAST_YEAR_BS_PANDL(stored);
				break;
			case "proposal":
				reg.setCommercialProposalFile(stored);
				break;
			case "po":
				reg.setPurchaseOrderFile(stored);
				break;
			default:
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_slot",
						"Unsupported slot. Use pan, gst, msmed, cancelledCheque, incorporation, balanceSheet, proposal, or po");
		}
		currentSession().update(reg);
		return toRegistrationMap(reg);
	}

	@Transactional(readOnly = true)
	public MobileDocumentService.MobileFileResource downloadRegistrationFile(
			int id, String slot, MobileUserClaims user) {
		requireSalesAccess(user);
		RegistrationMaster reg = requireEntity(currentSession(), RegistrationMaster.class, id,
				"Registration record not found");
		String normSlot = trim(slot).toLowerCase(Locale.ROOT);
		String filename;
		switch (normSlot) {
			case "pan":
				filename = reg.getPAN_CARD_FILE();
				break;
			case "gst":
				filename = reg.getGST_CERTIFICATE();
				break;
			case "msmed":
				filename = reg.getMSMED_FILE();
				break;
			case "cancelledcheque":
				filename = reg.getCANCLE_CHECKED_FILE();
				break;
			case "incorporation":
				filename = reg.getINCORPORATION_CERTIFICATE();
				break;
			case "balancesheet":
				filename = reg.getLAST_YEAR_BS_PANDL();
				break;
			case "proposal":
				filename = reg.getCommercialProposalFile();
				break;
			case "po":
				filename = reg.getPurchaseOrderFile();
				break;
			default:
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_slot", "Unsupported registration file slot");
		}
		return loadFile(filename, "Registration file not found for slot " + slot);
	}

	// -----------------------------------------------------------------------
	// Helpers
	// -----------------------------------------------------------------------

	private String storeFile(MultipartFile file, String prefix) {
		if (file == null || file.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_file", "Non-empty file is required");
		}
		String original = Paths.get(nonEmptyOr(file.getOriginalFilename(), "document.pdf")).getFileName().toString();
		String sanitized = original.replaceAll("[^a-zA-Z0-9._-]", "_");
		String stored = prefix + "-" + System.currentTimeMillis() + "-" + sanitized;
		try {
			Files.createDirectories(uploadRoot);
			Path dest = uploadRoot.resolve(stored).normalize();
			if (!dest.startsWith(uploadRoot)) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_filename", "Invalid file path");
			}
			Files.copy(file.getInputStream(), dest, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException ex) {
			throw new MobileApiException(HttpStatus.INTERNAL_SERVER_ERROR, "file_storage_error",
					"Unable to store registration file");
		}
		return stored;
	}

	private MobileDocumentService.MobileFileResource loadFile(String storedPath, String missingMessage) {
		String name = trim(storedPath);
		if (name.isEmpty() || "NA".equalsIgnoreCase(name)) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "file_not_found", missingMessage);
		}
		Path filePath = uploadRoot.resolve(Paths.get(name).getFileName().toString()).normalize();
		if (!filePath.startsWith(uploadRoot) || !Files.isRegularFile(filePath)) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "file_not_found", missingMessage);
		}
		try {
			long len = Files.size(filePath);
			return new MobileDocumentService.MobileFileResource(
					filePath.getFileName().toString(), len, new InputStreamResource(Files.newInputStream(filePath)));
		} catch (IOException ex) {
			throw new MobileApiException(HttpStatus.INTERNAL_SERVER_ERROR, "file_read_error",
					"Unable to read registration file");
		}
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	private static Map<String, Object> toLicenseMap(VELOX_LICENSE lic) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", lic.getSR_NO());
		map.put("vpId", nonEmptyOr(lic.getVP_ID(), "LIC-" + lic.getSR_NO()));
		map.put("clientName", nonEmptyOr(lic.getCLIENTNAME(), "NA"));
		map.put("endCustomerName", nonEmptyOr(lic.getENDCUSTOMERNAME(), "NA"));
		map.put("poNumber", nonEmptyOr(lic.getPONUMBER(), "NA"));
		map.put("poDate", nonEmptyOr(lic.getPODATE(), ""));
		map.put("supplierName", nonEmptyOr(lic.getSPPLIERNAMELICENSE(), "Velox"));
		map.put("vlStatus", nonEmptyOr(lic.getVL_STATUS(), "NA"));
		map.put("licenseStatus", nonEmptyOr(lic.getLICENSE_STATUS(), "Pending"));
		map.put("cmStatus", nonEmptyOr(lic.getCMSTATUS(), "Pending"));
		map.put("paymentStatus", nonEmptyOr(lic.getPayment_status(), "Pending"));
		map.put("maker", nonEmptyOr(lic.getMAKER(), "NA"));
		map.put("checker", nonEmptyOr(lic.getCHECKER(), ""));
		map.put("authorizer", nonEmptyOr(lic.getAUTHORIZER(), ""));
		map.put("raiseDate", nonEmptyOr(lic.getRaiseDate(), ""));
		map.put("smNote", nonEmptyOr(lic.getSMNote(), ""));
		map.put("bhNote", nonEmptyOr(lic.getBHNote(), ""));
		map.put("smRejectedReason", nonEmptyOr(lic.getSMRejectedReason(), ""));
		map.put("mdRejectedReason", nonEmptyOr(lic.getMDRejectedReason(), ""));
		return map;
	}

	private static Map<String, Object> toRegistrationMap(RegistrationMaster reg) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", reg.getSR_NO());
		map.put("rfId", nonEmptyOr(reg.getRF_id(), "RF-" + reg.getSR_NO()));
		map.put("companyName", nonEmptyOr(reg.getCOMPANY_NAME(), "NA"));
		map.put("registrationNo", nonEmptyOr(reg.getREGISTRATION_NO(), "NA"));
		map.put("contactPersonName", nonEmptyOr(reg.getCONTACT_PERSON_NAME(), "NA"));
		map.put("mobileNo", nonEmptyOr(reg.getMOBILE_NO(), "NA"));
		map.put("officeEmail", nonEmptyOr(reg.getEMAIL_ID_OFFICE(), "NA"));
		map.put("categoryType", nonEmptyOr(reg.getCATEGORY_TYPE(), "Partner"));
		map.put("status", nonEmptyOr(reg.getSTATUS(), "Pending"));
		map.put("salesManager", nonEmptyOr(reg.getSalesManager(), "NA"));
		map.put("submittedBy", nonEmptyOr(reg.getSubmittedBy(), "NA"));
		map.put("submittedDate", nonEmptyOr(reg.getSubmittedDate(), ""));
		map.put("approvedBy", nonEmptyOr(reg.getApprovedBy(), ""));
		map.put("rejectedBy", nonEmptyOr(reg.getRejectedBy(), ""));
		map.put("rejectReason", nonEmptyOr(reg.getRejectNoteAM(), ""));
		Map<String, String> files = new LinkedHashMap<>();
		files.put("pan", nonEmptyOr(reg.getPAN_CARD_FILE(), ""));
		files.put("gst", nonEmptyOr(reg.getGST_CERTIFICATE(), ""));
		files.put("msmed", nonEmptyOr(reg.getMSMED_FILE(), ""));
		files.put("cancelledCheque", nonEmptyOr(reg.getCANCLE_CHECKED_FILE(), ""));
		files.put("incorporation", nonEmptyOr(reg.getINCORPORATION_CERTIFICATE(), ""));
		files.put("balanceSheet", nonEmptyOr(reg.getLAST_YEAR_BS_PANDL(), ""));
		files.put("proposal", nonEmptyOr(reg.getCommercialProposalFile(), ""));
		files.put("po", nonEmptyOr(reg.getPurchaseOrderFile(), ""));
		map.put("files", files);
		return map;
	}
}
