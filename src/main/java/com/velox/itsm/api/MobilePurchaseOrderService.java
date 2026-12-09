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

import com.velox.itsm.model.FORM3;
import com.velox.itsm.model.Form2;
import com.velox.itsm.model.FormA;
import com.velox.itsm.model.PurchaseOrder;

/**
 * Purchase Orders, Collection Manager approvals, PO file attachments, and Sales handover forms (FormA, Form2, FORM3).
 */
@Service
@Transactional
public class MobilePurchaseOrderService {

	private static final DateTimeFormatter DATE_TIME_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
	private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

	private final SessionFactory sessionFactory;
	private final Path uploadRoot;

	public MobilePurchaseOrderService(
			SessionFactory sessionFactory,
			@Value("${mobile.upload-dir:C:/SCM}") String uploadDir) {
		this.sessionFactory = sessionFactory;
		this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listPurchaseOrders(
			String scope, String customerName, MobileUserClaims user) {
		requireSalesAccess(user);
		String normScope = trim(scope).toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		StringBuilder hql = new StringBuilder("FROM PurchaseOrder WHERE 1=1 ");
		if ("mine".equals(normScope)) {
			hql.append("AND submittedby = :actor ");
		} else if ("sm-pending".equals(normScope)) {
			hql.append("AND vlx_status = 'PO Raised' ");
		} else if ("collection-pending".equals(normScope)) {
			hql.append("AND vlx_status IN ('Approved By Sales Manager','Sent For Collection Approval') ");
		} else if ("approved".equals(normScope)) {
			hql.append("AND vlx_status = 'Approved By Collection Manager' ");
		} else if ("rejected".equals(normScope)) {
			hql.append("AND vlx_status IN ('Rejected By Sales Manager','Rejected By Collection Manager') ");
		} else if ("masked".equals(normScope)) {
			hql.append("AND MassPOFile IS NOT NULL AND MassPOFile <> '' AND MassPOFile <> 'NA' ");
		}
		if (!trim(customerName).isEmpty()) {
			hql.append("AND customername = :customer ");
		}
		hql.append("ORDER BY SR_NO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (hql.indexOf(":actor") >= 0) {
			query.setParameter("actor", actor);
		}
		if (!trim(customerName).isEmpty()) {
			query.setParameter("customer", trim(customerName));
		}
		List<PurchaseOrder> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (PurchaseOrder po : rows) {
			out.add(toPurchaseOrderMap(po));
		}
		return out;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getPurchaseOrder(int id, MobileUserClaims user) {
		requireSalesAccess(user);
		PurchaseOrder po = requireEntity(currentSession(), PurchaseOrder.class, id, "Purchase Order not found");
		return toPurchaseOrderMap(po);
	}

	public Map<String, Object> createPurchaseOrder(Map<String, Object> body, MobileUserClaims user) {
		requireSalesAccess(user);
		int srNo = nextId(currentSession(), "PurchaseOrder", "SR_NO");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		PurchaseOrder po = new PurchaseOrder();
		po.setSR_NO(srNo);
		po.setVlx_id(optField(body, "vlxId", "PO-" + srNo));
		po.setVlx_status("PO Raised");
		po.setPurchaseOrderType(optField(body, "purchaseOrderType", "Standard"));
		po.setPurchaseNumber(reqField(body, "purchaseNumber"));
		po.setPurchaseDate(optField(body, "purchaseDate", LocalDate.now().format(DATE_FMT)));
		po.setPoraisedate(nowStr);
		po.setCustomername(reqField(body, "customerName"));
		po.setEndCustomer(optField(body, "endCustomer", po.getCustomername()));
		po.setCustomerEmail(optField(body, "customerEmail", "NA"));
		po.setProductSuitName(optField(body, "productSuit", "NA"));
		po.setSecurityToolName(optField(body, "securityTool", "NA"));
		po.setProddescrip(optField(body, "description", ""));
		po.setProdliscense(optField(body, "productLicense", "NA"));
		po.setProdamount(optField(body, "amount", "0"));
		po.setPaymentterms(optField(body, "paymentTerms", "NA"));
		po.setProposal_type(optField(body, "proposalType", "Standard"));
		po.setProposal_id(optField(body, "proposalId", "NA"));
		po.setPoReference_No(optField(body, "poReferenceNo", ""));
		po.setWarrantystart(optField(body, "warrantyStart", ""));
		po.setWarrantyend(optField(body, "warrantyEnd", ""));
		po.setAmcStartDate(optField(body, "amcStartDate", ""));
		po.setAmcEndDate(optField(body, "amcEndDate", ""));
		po.setAdvaninvoice(optField(body, "advanceInvoice", "No"));
		po.setSI_Note(optField(body, "siNote", ""));
		po.setFormAB_status("Pending");
		po.setForm3_status("Pending");
		po.setKOM_Status("Pending");
		po.setSubmittedby(actor);
		po.setCompany_MD(nonEmptyOr(user.getCompany(), "Velox"));
		currentSession().save(po);
		return toPurchaseOrderMap(po);
	}

	public Map<String, Object> smReviewPurchaseOrder(int id, Map<String, Object> body, MobileUserClaims user) {
		requireRole(user, "Sales_Manager", "Admin");
		PurchaseOrder po = requireEntity(currentSession(), PurchaseOrder.class, id, "Purchase Order not found");
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		if ("approve".equals(decision)) {
			po.setVlx_status("Approved By Sales Manager");
			po.setPO_First_Approver(actor);
			po.setApprovedby(actor);
			po.setApproveddate(nowStr);
			po.setSM_Note(optField(body, "note", ""));
		} else if ("reject".equals(decision)) {
			po.setVlx_status("Rejected By Sales Manager");
			po.setRejectedBySM(actor);
			po.setRejectedSMDate(nowStr);
			po.setSMRejectedReason(reqField(body, "reason"));
			po.setSM_Note(optField(body, "note", ""));
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(po);
		return toPurchaseOrderMap(po);
	}

	public Map<String, Object> collectionReviewPurchaseOrder(
			int id, Map<String, Object> body, MobileUserClaims user) {
		requireRole(user, "Collection_Manager", "Finance", "MD", "Admin");
		PurchaseOrder po = requireEntity(currentSession(), PurchaseOrder.class, id, "Purchase Order not found");
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		if ("approve".equals(decision)) {
			po.setVlx_status("Approved By Collection Manager");
			po.setPO_Second_Approver(actor);
			po.setApprovedby(actor);
			po.setApproveddate(nowStr);
			po.setAM_Note(optField(body, "note", ""));
		} else if ("reject".equals(decision)) {
			po.setVlx_status("Rejected By Collection Manager");
			po.setAM_Note(reqField(body, "reason"));
			po.setApproveddate(nowStr);
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(po);
		return toPurchaseOrderMap(po);
	}

	public Map<String, Object> updatePurchaseOrderFormStatus(
			int id, Map<String, Object> body, MobileUserClaims user) {
		requireSalesAccess(user);
		PurchaseOrder po = requireEntity(currentSession(), PurchaseOrder.class, id, "Purchase Order not found");
		if (body != null) {
			if (body.get("formABStatus") != null) {
				po.setFormAB_status(optField(body, "formABStatus", po.getFormAB_status()));
				po.setFormABfillby(nonEmptyOr(user.getFullname(), user.getUsername()));
				po.setFormABfilldate(LocalDateTime.now().format(DATE_TIME_FMT));
			}
			if (body.get("form3Status") != null) {
				po.setForm3_status(optField(body, "form3Status", po.getForm3_status()));
			}
			if (body.get("komStatus") != null) {
				po.setKOM_Status(optField(body, "komStatus", po.getKOM_Status()));
			}
		}
		currentSession().update(po);
		return toPurchaseOrderMap(po);
	}

	public Map<String, Object> uploadPurchaseOrderFile(
			int id, String slot, MultipartFile file, MobileUserClaims user) {
		requireSalesAccess(user);
		PurchaseOrder po = requireEntity(currentSession(), PurchaseOrder.class, id, "Purchase Order not found");
		String normSlot = trim(slot).toLowerCase(Locale.ROOT);
		if (normSlot.isEmpty()) {
			normSlot = "po";
		}
		String stored = storeFile(file, "po-" + id + "-" + normSlot);
		switch (normSlot) {
			case "po":
				po.setPouploadfile(stored);
				break;
			case "advanceinvoice":
				po.setAdvinvoicefile(stored);
				break;
			case "maskedpo":
				po.setMassPOFile(stored);
				break;
			case "invoice":
				po.setInvoiceFile(stored);
				break;
			case "attendance":
				po.setAttendanceFile(stored);
				break;
			case "calculation":
				po.setCalculationFile(stored);
				break;
			default:
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_slot",
						"Unsupported slot. Use po, advanceInvoice, maskedPo, invoice, attendance, or calculation");
		}
		currentSession().update(po);
		return toPurchaseOrderMap(po);
	}

	@Transactional(readOnly = true)
	public MobileDocumentService.MobileFileResource downloadPurchaseOrderFile(
			int id, String slot, MobileUserClaims user) {
		requireSalesAccess(user);
		PurchaseOrder po = requireEntity(currentSession(), PurchaseOrder.class, id, "Purchase Order not found");
		String normSlot = trim(slot).toLowerCase(Locale.ROOT);
		String filename;
		switch (normSlot) {
			case "po":
				filename = po.getPouploadfile();
				break;
			case "advanceinvoice":
				filename = po.getAdvinvoicefile();
				break;
			case "maskedpo":
				filename = po.getMassPOFile();
				break;
			case "invoice":
				filename = po.getInvoiceFile();
				break;
			case "attendance":
				filename = po.getAttendanceFile();
				break;
			case "calculation":
				filename = po.getCalculationFile();
				break;
			default:
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_slot", "Unsupported PO file slot");
		}
		return loadFile(filename, "Purchase Order file not found for slot " + slot);
	}

	// -----------------------------------------------------------------------
	// Sales Onboarding Forms (FormA, Form2, FORM3)
	// -----------------------------------------------------------------------

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listFormA(String poNumber, MobileUserClaims user) {
		requireSalesAccess(user);
		StringBuilder hql = new StringBuilder("FROM FormA WHERE 1=1 ");
		if (!trim(poNumber).isEmpty()) {
			hql.append("AND formAPOno = :po ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!trim(poNumber).isEmpty()) {
			query.setParameter("po", trim(poNumber));
		}
		List<FormA> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (FormA row : rows) {
			out.add(toFormAMap(row));
		}
		return out;
	}

	public Map<String, Object> createFormA(Map<String, Object> body, MobileUserClaims user) {
		requireSalesAccess(user);
		int srNo = nextId(currentSession(), "FormA", "SR_NO");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		FormA form = new FormA();
		form.setSR_NO(srNo);
		form.setVlx_id(optField(body, "vlxId", "FORMA-" + srNo));
		form.setVlx_status(optField(body, "status", "Submitted"));
		form.setFormAPOno(reqField(body, "poNumber"));
		form.setDateforma(optField(body, "date", LocalDate.now().format(DATE_FMT)));
		form.setRaisedate(nowStr);
		form.setSalemangname(optField(body, "salesManagerName", actor));
		form.setCustomerpartyname(reqField(body, "customerPartyName"));
		form.setCustomerprojectname(optField(body, "customerProjectName", "NA"));
		form.setCustomertechpersonname(optField(body, "customerTechPerson", "NA"));
		form.setCustomercontactnumber(optField(body, "customerContact", "NA"));
		form.setCustomeremailid(optField(body, "customerEmail", "NA"));
		form.setImplementorpartyname(optField(body, "implementorPartyName", "NA"));
		form.setImplementortechpersonname(optField(body, "implementorTechPerson", "NA"));
		form.setImplementorcontactnumber(optField(body, "implementorContact", "NA"));
		form.setImplementoremailid(optField(body, "implementorEmail", "NA"));
		form.setEndcustomerpartyname(optField(body, "endCustomerPartyName", form.getCustomerpartyname()));
		form.setEndcustomercontactnumber(optField(body, "endCustomerContact", "NA"));
		form.setSubmittedby(actor);
		form.setFormABfillby(actor);
		form.setFormABfilldate(nowStr);
		currentSession().save(form);
		return toFormAMap(form);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listForm2(String poNumber, MobileUserClaims user) {
		requireSalesAccess(user);
		StringBuilder hql = new StringBuilder("FROM Form2 WHERE 1=1 ");
		if (!trim(poNumber).isEmpty()) {
			hql.append("AND form2PONo = :po ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!trim(poNumber).isEmpty()) {
			query.setParameter("po", trim(poNumber));
		}
		List<Form2> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (Form2 row : rows) {
			out.add(toForm2Map(row));
		}
		return out;
	}

	public Map<String, Object> createForm2(Map<String, Object> body, MobileUserClaims user) {
		requireSalesAccess(user);
		int srNo = nextId(currentSession(), "Form2", "SR_NO");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		Form2 form = new Form2();
		form.setSR_NO(srNo);
		form.setVlx_id(optField(body, "vlxId", "FORM2-" + srNo));
		form.setVlx_status(optField(body, "status", "Submitted"));
		form.setForm2PONo(reqField(body, "poNumber"));
		form.setForm2customername(reqField(body, "customerName"));
		form.setForm2date(optField(body, "date", LocalDate.now().format(DATE_FMT)));
		form.setRaisedate(nowStr);
		form.setRPFTIMELINES(optField(body, "rfpTimelines", "NA"));
		form.setPotimeline(optField(body, "poTimeline", "NA"));
		form.setFirstinvoicegeneratedate(optField(body, "firstInvoiceGenerateDate", ""));
		form.setCustomerflowchartpayment(optField(body, "paymentFlowchart", ""));
		form.setProjstartdate(optField(body, "projectStartDate", ""));
		form.setProjenddate(optField(body, "projectEndDate", ""));
		form.setPymentterms(optField(body, "paymentTerms", "NA"));
		form.setProjecthead(optField(body, "projectHead", "NA"));
		form.setCustomerflowchartRemarks(optField(body, "remarks", ""));
		form.setSubmittedby(actor);
		form.setFormABfillby(actor);
		form.setFormABfilldate(nowStr);
		currentSession().save(form);
		return toForm2Map(form);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listForm3(String poNumber, MobileUserClaims user) {
		requireSalesAccess(user);
		StringBuilder hql = new StringBuilder("FROM FORM3 WHERE 1=1 ");
		if (!trim(poNumber).isEmpty()) {
			hql.append("AND form3PONo = :po ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!trim(poNumber).isEmpty()) {
			query.setParameter("po", trim(poNumber));
		}
		List<FORM3> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (FORM3 row : rows) {
			out.add(toForm3Map(row));
		}
		return out;
	}

	public Map<String, Object> createForm3(Map<String, Object> body, MobileUserClaims user) {
		requireSalesAccess(user);
		int srNo = nextId(currentSession(), "FORM3", "SR_NO");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		FORM3 form = new FORM3();
		form.setSR_NO(srNo);
		form.setForm3PONo(reqField(body, "poNumber"));
		form.setCUSTOMER_NAME(reqField(body, "customerName"));
		form.setPROJECT_NAME(optField(body, "projectName", "NA"));
		form.setPROJECT_IMPL_NAME(optField(body, "projectImplName", "NA"));
		form.setT_Date(optField(body, "date", LocalDate.now().format(DATE_FMT)));
		form.setRaisedate(nowStr);
		form.setVP_id(optField(body, "vpId", "NA"));
		form.setVP_status(optField(body, "status", "Submitted"));
		form.setSERVER_AVAILABILITY(optField(body, "serverAvailability", "Pending"));
		form.setINSTALL_VELOX_LICENSE(optField(body, "installVeloxLicense", "Pending"));
		form.setUAT_TESTING(optField(body, "uatTesting", "Pending"));
		form.setPRODUCT_GO_LIVE(optField(body, "productGoLive", "Pending"));
		form.setROLLOUT(optField(body, "rollout", "Pending"));
		form.setDEMO_LIVE(optField(body, "demoLive", "Pending"));
		form.setPAYMENT_TERMS(optField(body, "paymentTerms", "NA"));
		form.setSIGNOFF(optField(body, "signOff", "Pending"));
		form.setSALES_MANAGER_NAME(optField(body, "salesManagerName", "NA"));
		form.setEND_CUSTOMER_NAME(optField(body, "endCustomerName", form.getCUSTOMER_NAME()));
		form.setForm3Fillby(user.getUsername());
		form.setForm3FillbyFullName(actor);
		form.setForm3FillDate(nowStr);
		currentSession().save(form);
		return toForm3Map(form);
	}

	// -----------------------------------------------------------------------
	// Helpers
	// -----------------------------------------------------------------------

	private String storeFile(MultipartFile file, String prefix) {
		if (file == null || file.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_file", "Non-empty file is required");
		}
		String original = Paths.get(nonEmptyOr(file.getOriginalFilename(), "po.pdf")).getFileName().toString();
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
					"Unable to store PO file");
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
					"Unable to read PO file");
		}
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	private static Map<String, Object> toPurchaseOrderMap(PurchaseOrder po) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", po.getSR_NO());
		map.put("vlxId", nonEmptyOr(po.getVlx_id(), "PO-" + po.getSR_NO()));
		map.put("status", nonEmptyOr(po.getVlx_status(), "NA"));
		map.put("purchaseOrderType", nonEmptyOr(po.getPurchaseOrderType(), "Standard"));
		map.put("purchaseNumber", nonEmptyOr(po.getPurchaseNumber(), "NA"));
		map.put("purchaseDate", nonEmptyOr(po.getPurchaseDate(), ""));
		map.put("customerName", nonEmptyOr(po.getCustomername(), "NA"));
		map.put("endCustomer", nonEmptyOr(po.getEndCustomer(), "NA"));
		map.put("customerEmail", nonEmptyOr(po.getCustomerEmail(), ""));
		map.put("productSuit", nonEmptyOr(po.getProductSuitName(), "NA"));
		map.put("securityTool", nonEmptyOr(po.getSecurityToolName(), "NA"));
		map.put("amount", nonEmptyOr(po.getProdamount(), "0"));
		map.put("paymentTerms", nonEmptyOr(po.getPaymentterms(), "NA"));
		map.put("proposalId", nonEmptyOr(po.getProposal_id(), "NA"));
		map.put("formABStatus", nonEmptyOr(po.getFormAB_status(), "Pending"));
		map.put("form3Status", nonEmptyOr(po.getForm3_status(), "Pending"));
		map.put("komStatus", nonEmptyOr(po.getKOM_Status(), "Pending"));
		map.put("submittedBy", nonEmptyOr(po.getSubmittedby(), "NA"));
		map.put("approvedBy", nonEmptyOr(po.getApprovedby(), ""));
		map.put("approvedDate", nonEmptyOr(po.getApproveddate(), ""));
		map.put("smNote", nonEmptyOr(po.getSM_Note(), ""));
		map.put("amNote", nonEmptyOr(po.getAM_Note(), ""));
		map.put("smRejectedReason", nonEmptyOr(po.getSMRejectedReason(), ""));
		Map<String, String> files = new LinkedHashMap<>();
		files.put("po", nonEmptyOr(po.getPouploadfile(), ""));
		files.put("advanceInvoice", nonEmptyOr(po.getAdvinvoicefile(), ""));
		files.put("maskedPo", nonEmptyOr(po.getMassPOFile(), ""));
		files.put("invoice", nonEmptyOr(po.getInvoiceFile(), ""));
		files.put("attendance", nonEmptyOr(po.getAttendanceFile(), ""));
		files.put("calculation", nonEmptyOr(po.getCalculationFile(), ""));
		map.put("files", files);
		return map;
	}

	private static Map<String, Object> toFormAMap(FormA f) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", f.getSR_NO());
		map.put("vlxId", nonEmptyOr(f.getVlx_id(), "FORMA-" + f.getSR_NO()));
		map.put("poNumber", nonEmptyOr(f.getFormAPOno(), "NA"));
		map.put("status", nonEmptyOr(f.getVlx_status(), "NA"));
		map.put("salesManagerName", nonEmptyOr(f.getSalemangname(), "NA"));
		map.put("customerPartyName", nonEmptyOr(f.getCustomerpartyname(), "NA"));
		map.put("customerProjectName", nonEmptyOr(f.getCustomerprojectname(), "NA"));
		map.put("implementorPartyName", nonEmptyOr(f.getImplementorpartyname(), "NA"));
		map.put("endCustomerPartyName", nonEmptyOr(f.getEndcustomerpartyname(), "NA"));
		map.put("submittedBy", nonEmptyOr(f.getSubmittedby(), "NA"));
		map.put("date", nonEmptyOr(f.getDateforma(), ""));
		return map;
	}

	private static Map<String, Object> toForm2Map(Form2 f) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", f.getSR_NO());
		map.put("vlxId", nonEmptyOr(f.getVlx_id(), "FORM2-" + f.getSR_NO()));
		map.put("poNumber", nonEmptyOr(f.getForm2PONo(), "NA"));
		map.put("customerName", nonEmptyOr(f.getForm2customername(), "NA"));
		map.put("status", nonEmptyOr(f.getVlx_status(), "NA"));
		map.put("projectHead", nonEmptyOr(f.getProjecthead(), "NA"));
		map.put("paymentTerms", nonEmptyOr(f.getPymentterms(), "NA"));
		map.put("projectStartDate", nonEmptyOr(f.getProjstartdate(), ""));
		map.put("projectEndDate", nonEmptyOr(f.getProjenddate(), ""));
		map.put("submittedBy", nonEmptyOr(f.getSubmittedby(), "NA"));
		return map;
	}

	private static Map<String, Object> toForm3Map(FORM3 f) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", f.getSR_NO());
		map.put("poNumber", nonEmptyOr(f.getForm3PONo(), "NA"));
		map.put("customerName", nonEmptyOr(f.getCUSTOMER_NAME(), "NA"));
		map.put("projectName", nonEmptyOr(f.getPROJECT_NAME(), "NA"));
		map.put("status", nonEmptyOr(f.getVP_status(), "NA"));
		map.put("salesManagerName", nonEmptyOr(f.getSALES_MANAGER_NAME(), "NA"));
		map.put("endCustomerName", nonEmptyOr(f.getEND_CUSTOMER_NAME(), "NA"));
		map.put("signOff", nonEmptyOr(f.getSIGNOFF(), "Pending"));
		map.put("filledBy", nonEmptyOr(f.getForm3FillbyFullName(), "NA"));
		map.put("date", nonEmptyOr(f.getT_Date(), ""));
		return map;
	}
}
