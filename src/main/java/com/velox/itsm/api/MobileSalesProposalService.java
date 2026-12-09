package com.velox.itsm.api;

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

import com.velox.itsm.model.OtherCost;
import com.velox.itsm.model.PriceMaster;
import com.velox.itsm.model.ReviseManualProposal;
import com.velox.itsm.model.ReviseProposal;
import com.velox.itsm.model.VELOXPROPOSAL;

/**
 * Proposals, revised/manual proposal workflows, pricing catalog lookup, and sales overview metrics.
 */
@Service
@Transactional
public class MobileSalesProposalService {

	private static final DateTimeFormatter DATE_TIME_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");

	private final SessionFactory sessionFactory;
	private final Path uploadRoot;

	public MobileSalesProposalService(
			SessionFactory sessionFactory,
			@Value("${mobile.upload-dir:C:/SCM}") String uploadDir) {
		this.sessionFactory = sessionFactory;
		this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getSalesDashboard(MobileUserClaims user) {
		requireSalesAccess(user);
		long totalProposals = count("SELECT count(SR_NO) FROM VELOXPROPOSAL");
		long pendingSmProposals = count(
				"SELECT count(SR_NO) FROM VELOXPROPOSAL WHERE vlx_status IN ('Sent For SALES Approval','Re-Send For SALES Approval')");
		long pendingMdProposals = count(
				"SELECT count(SR_NO) FROM VELOXPROPOSAL WHERE vlx_status = 'Velox Proposal Approved'");
		long approvedProposals = count(
				"SELECT count(SR_NO) FROM VELOXPROPOSAL WHERE vlx_status = 'Approved By MD'");
		long totalPurchaseOrders = count("SELECT count(SR_NO) FROM PurchaseOrder");
		long pendingCollectionPos = count(
				"SELECT count(SR_NO) FROM PurchaseOrder WHERE vlx_status IN ('PO Raised','Approved By Sales Manager')");
		long totalLicenses = count("SELECT count(SR_NO) FROM VELOX_LICENSE");
		long pendingRegistrations = count(
				"SELECT count(SR_NO) FROM RegistrationMaster WHERE STATUS IN ('Pending','Sent For Approval')");

		Map<String, Object> summary = new LinkedHashMap<>();
		summary.put("totalProposals", totalProposals);
		summary.put("pendingSmProposals", pendingSmProposals);
		summary.put("pendingMdProposals", pendingMdProposals);
		summary.put("approvedProposals", approvedProposals);
		summary.put("totalPurchaseOrders", totalPurchaseOrders);
		summary.put("pendingCollectionPos", pendingCollectionPos);
		summary.put("totalLicenses", totalLicenses);
		summary.put("pendingRegistrations", pendingRegistrations);
		return summary;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getPricingCatalog(String productSuit, String priceType) {
		StringBuilder hql = new StringBuilder("FROM PriceMaster WHERE 1=1 ");
		if (!trim(productSuit).isEmpty()) {
			hql.append("AND PRODUCT_SUIT = :suite ");
		}
		if (!trim(priceType).isEmpty()) {
			hql.append("AND PRICE_TYPE = :priceType ");
		}
		hql.append("ORDER BY Id DESC");
		Query priceQuery = currentSession().createQuery(hql.toString());
		if (!trim(productSuit).isEmpty()) {
			priceQuery.setParameter("suite", trim(productSuit));
		}
		if (!trim(priceType).isEmpty()) {
			priceQuery.setParameter("priceType", trim(priceType));
		}
		List<PriceMaster> prices = priceQuery.list();
		List<Map<String, Object>> priceList = new ArrayList<>(prices.size());
		for (PriceMaster pm : prices) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("id", pm.getId());
			item.put("productSuit", nonEmptyOr(pm.getPRODUCT_SUIT(), "NA"));
			item.put("productName", nonEmptyOr(pm.getPRODUCT_NAME(), "NA"));
			item.put("priceType", nonEmptyOr(pm.getPRICE_TYPE(), "NA"));
			item.put("cloudType", nonEmptyOr(pm.getCLOUD_TYPE(), "NA"));
			item.put("apexMode", nonEmptyOr(pm.getAPEXMODE(), "0"));
			item.put("capexMode", nonEmptyOr(pm.getCAPEXMODE(), "0"));
			item.put("perpetual", nonEmptyOr(pm.getPREPECTUAL(), "0"));
			item.put("subscriptionType", nonEmptyOr(pm.getSUBSCRIPTIONTYPE(), "NA"));
			item.put("licenseType", nonEmptyOr(pm.getLICENTYPE(), "NA"));
			item.put("amcPrice", nonEmptyOr(pm.getAMCPRICE(), "0"));
			item.put("amcTotal", nonEmptyOr(pm.getAMCTOTAL(), "0"));
			priceList.add(item);
		}

		List<OtherCost> otherCosts = currentSession().createQuery("FROM OtherCost ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> costList = new ArrayList<>(otherCosts.size());
		for (OtherCost oc : otherCosts) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("id", oc.getSR_NO());
			item.put("engineerType", nonEmptyOr(oc.getENGINEERTYPE(), "NA"));
			item.put("engineerCost", nonEmptyOr(oc.getENGINEERCOST(), "0"));
			item.put("implementorCost", nonEmptyOr(oc.getIMPLEMENTORCOST(), "0"));
			item.put("implementCost", nonEmptyOr(oc.getIMPLEMENTCOST(), "0"));
			item.put("typePercentage", nonEmptyOr(oc.getTYPEPERCENTAGE(), "0"));
			item.put("totalOtherCost", nonEmptyOr(oc.getTOTALOTHERCOST(), "0"));
			costList.add(item);
		}

		Map<String, Object> catalog = new LinkedHashMap<>();
		catalog.put("prices", priceList);
		catalog.put("otherCosts", costList);
		return catalog;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listProposals(
			String scope, String proposalType, String clientName, MobileUserClaims user) {
		requireSalesAccess(user);
		String normScope = trim(scope).toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());

		StringBuilder hql = new StringBuilder("FROM VELOXPROPOSAL WHERE 1=1 ");
		if ("mine".equals(normScope)) {
			hql.append("AND submittedby = :actor ");
		} else if ("sm-pending".equals(normScope)) {
			hql.append("AND vlx_status IN ('Sent For SALES Approval','Re-Send For SALES Approval') ");
		} else if ("md-pending".equals(normScope)) {
			hql.append("AND vlx_status = 'Velox Proposal Approved' ");
		} else if ("approved".equals(normScope)) {
			hql.append("AND vlx_status = 'Approved By MD' ");
		} else if ("rejected".equals(normScope)) {
			hql.append("AND vlx_status IN ('Rejected By Sales Manager','Rejected By MD') ");
		}
		if (!trim(proposalType).isEmpty()) {
			hql.append("AND PROPOSALTYPE = :ptype ");
		}
		if (!trim(clientName).isEmpty()) {
			hql.append("AND CLIENT_NAME = :client ");
		}
		hql.append("ORDER BY SR_NO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (hql.indexOf(":actor") >= 0) {
			query.setParameter("actor", actor);
		}
		if (!trim(proposalType).isEmpty()) {
			query.setParameter("ptype", trim(proposalType));
		}
		if (!trim(clientName).isEmpty()) {
			query.setParameter("client", trim(clientName));
		}
		List<VELOXPROPOSAL> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (VELOXPROPOSAL vp : rows) {
			out.add(toProposalMap(vp));
		}
		return out;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getProposal(int id, MobileUserClaims user) {
		requireSalesAccess(user);
		VELOXPROPOSAL vp = requireEntity(currentSession(), VELOXPROPOSAL.class, id, "Proposal not found");
		return toProposalMap(vp);
	}

	public Map<String, Object> createProposal(Map<String, Object> body, MobileUserClaims user) {
		requireSalesAccess(user);
		int srNo = nextId(currentSession(), "VELOXPROPOSAL", "SR_NO");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		VELOXPROPOSAL vp = new VELOXPROPOSAL();
		vp.setSR_NO(srNo);
		vp.setVlx_id(optField(body, "vlxId", "VP-" + srNo));
		vp.setVp_id(optField(body, "vpId", "VP-" + srNo));
		vp.setVlx_status("Sent For SALES Approval");
		vp.setSubmittedby(actor);
		vp.setSubmittedDate(nowStr);
		vp.setCLIENT_NAME(reqField(body, "clientName"));
		vp.setENDCUSTOMERNAME(optField(body, "endCustomerName", vp.getCLIENT_NAME()));
		vp.setPRODUCT_SUITNAME(optField(body, "productSuit", "NA"));
		vp.setPRODUCT_NAME(optField(body, "productName", "NA"));
		vp.setPRODUCT_DESCRIPTION(optField(body, "productDescription", ""));
		vp.setPROPOSALTYPE(optField(body, "proposalType", "Standard"));
		vp.setProposal_For(optField(body, "proposalFor", "Direct"));
		vp.setPartner_Name(optField(body, "partnerName", "NA"));
		vp.setCONTACTPERSON(optField(body, "contactPerson", "NA"));
		vp.setQUANTITY(optField(body, "quantity", "1"));
		vp.setUNIT_RATE(optField(body, "unitRate", "0"));
		vp.setTOTAL_PRCE(optField(body, "totalPrice", "0"));
		vp.setSUB_TOTAL_A(optField(body, "subTotalA", "0"));
		vp.setSUB_TOTAL_B(optField(body, "subTotalB", "0"));
		vp.setSUBTOTALC(optField(body, "subTotalC", "0"));
		vp.setGST18PERCENTAGE(optField(body, "gst18", "0"));
		vp.setGRAND_TOTAL(optField(body, "grandTotal", "0"));
		vp.setManualAmount(optField(body, "manualAmount", ""));
		vp.setPOREFERENCENO(optField(body, "poReferenceNo", ""));
		vp.setSInote(optField(body, "siNote", ""));
		vp.setProduct_details(optField(body, "productDetails", ""));
		vp.setReviseProposalVersion("0");
		vp.setReviseManualProposalVersion("0");
		currentSession().save(vp);
		return toProposalMap(vp);
	}

	public Map<String, Object> updateProposal(int id, Map<String, Object> body, MobileUserClaims user) {
		requireSalesAccess(user);
		VELOXPROPOSAL vp = requireEntity(currentSession(), VELOXPROPOSAL.class, id, "Proposal not found");
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		if (body != null) {
			if (body.get("clientName") != null) {
				vp.setCLIENT_NAME(optField(body, "clientName", vp.getCLIENT_NAME()));
			}
			if (body.get("productSuit") != null) {
				vp.setPRODUCT_SUITNAME(optField(body, "productSuit", vp.getPRODUCT_SUITNAME()));
			}
			if (body.get("productName") != null) {
				vp.setPRODUCT_NAME(optField(body, "productName", vp.getPRODUCT_NAME()));
			}
			if (body.get("grandTotal") != null) {
				vp.setGRAND_TOTAL(optField(body, "grandTotal", vp.getGRAND_TOTAL()));
			}
			if (body.get("manualAmount") != null) {
				vp.setManualAmount(optField(body, "manualAmount", vp.getManualAmount()));
			}
			if (body.get("siNote") != null) {
				vp.setSInote(optField(body, "siNote", vp.getSInote()));
			}
		}
		vp.setReSendBySI(actor);
		vp.setReSendSIDate(nowStr);
		vp.setVlx_status("Re-Send For SALES Approval");
		currentSession().update(vp);
		return toProposalMap(vp);
	}

	public Map<String, Object> smReviewProposal(int id, Map<String, Object> body, MobileUserClaims user) {
		requireRole(user, "Sales_Manager", "Admin");
		VELOXPROPOSAL vp = requireEntity(currentSession(), VELOXPROPOSAL.class, id, "Proposal not found");
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		if ("approve".equals(decision)) {
			vp.setVlx_status("Velox Proposal Approved");
			vp.setCheckedby(actor);
			vp.setCheckedDate(nowStr);
			vp.setSMNote(optField(body, "note", ""));
		} else if ("reject".equals(decision)) {
			vp.setVlx_status("Rejected By Sales Manager");
			vp.setRejectedBySM(actor);
			vp.setRejectedSMDate(nowStr);
			vp.setSMRejectedReason(reqField(body, "reason"));
			vp.setSMNote(optField(body, "note", ""));
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(vp);
		return toProposalMap(vp);
	}

	public Map<String, Object> mdReviewProposal(int id, Map<String, Object> body, MobileUserClaims user) {
		requireRole(user, "MD", "Admin", "Head_Projects");
		VELOXPROPOSAL vp = requireEntity(currentSession(), VELOXPROPOSAL.class, id, "Proposal not found");
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		if ("approve".equals(decision)) {
			vp.setVlx_status("Approved By MD");
			vp.setAuthorizedby(actor);
			vp.setAuthorizedDate(nowStr);
			vp.setMDNote(optField(body, "note", ""));
		} else if ("reject".equals(decision)) {
			vp.setVlx_status("Rejected By MD");
			vp.setRejectedByMD(actor);
			vp.setRejectedMDDate(nowStr);
			vp.setMDRejectedReason(reqField(body, "reason"));
			vp.setMDNote(optField(body, "note", ""));
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(vp);
		return toProposalMap(vp);
	}

	public Map<String, Object> uploadProposalFile(int id, MultipartFile file, MobileUserClaims user) {
		requireSalesAccess(user);
		VELOXPROPOSAL vp = requireEntity(currentSession(), VELOXPROPOSAL.class, id, "Proposal not found");
		String stored = storeFile(file, "proposal-" + id);
		vp.setVELOX_PROPOSAL_PATH(stored);
		currentSession().update(vp);
		return toProposalMap(vp);
	}

	@Transactional(readOnly = true)
	public MobileDocumentService.MobileFileResource downloadProposalFile(int id, MobileUserClaims user) {
		requireSalesAccess(user);
		VELOXPROPOSAL vp = requireEntity(currentSession(), VELOXPROPOSAL.class, id, "Proposal not found");
		return loadFile(vp.getVELOX_PROPOSAL_PATH(), "Proposal file not found");
	}

	// -----------------------------------------------------------------------
	// Revised & Manual Revised Proposals
	// -----------------------------------------------------------------------

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listRevisions(String kind, String statusFilter, MobileUserClaims user) {
		requireSalesAccess(user);
		boolean manual = "manual".equalsIgnoreCase(trim(kind));
		String entity = manual ? "ReviseManualProposal" : "ReviseProposal";
		StringBuilder hql = new StringBuilder("FROM " + entity + " WHERE 1=1 ");
		if (!trim(statusFilter).isEmpty()) {
			hql.append("AND vlx_status = :status ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!trim(statusFilter).isEmpty()) {
			query.setParameter("status", trim(statusFilter));
		}
		List<Object> rows = query.list();
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (Object row : rows) {
			out.add(manual ? toReviseManualMap((ReviseManualProposal) row) : toReviseMap((ReviseProposal) row));
		}
		return out;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getRevision(int id, String kind, MobileUserClaims user) {
		requireSalesAccess(user);
		if ("manual".equalsIgnoreCase(trim(kind))) {
			ReviseManualProposal row = requireEntity(currentSession(), ReviseManualProposal.class, id,
					"Manual revised proposal not found");
			return toReviseManualMap(row);
		}
		ReviseProposal row = requireEntity(currentSession(), ReviseProposal.class, id,
				"Revised proposal not found");
		return toReviseMap(row);
	}

	public Map<String, Object> createRevision(int proposalId, Map<String, Object> body, MobileUserClaims user) {
		requireSalesAccess(user);
		VELOXPROPOSAL vp = requireEntity(currentSession(), VELOXPROPOSAL.class, proposalId, "Proposal not found");
		String kind = optField(body, "kind", "standard").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		if ("manual".equals(kind)) {
			int nextVer = parseIntOrZero(vp.getReviseManualProposalVersion()) + 1;
			vp.setReviseManualProposalVersion(String.valueOf(nextVer));
			currentSession().update(vp);

			int revId = nextId(currentSession(), "ReviseManualProposal", "SR_NO");
			ReviseManualProposal rev = new ReviseManualProposal();
			rev.setSR_NO(revId);
			rev.setVlx_id(vp.getVlx_id());
			rev.setVp_id(nonEmptyOr(vp.getVp_id(), String.valueOf(vp.getSR_NO())));
			rev.setVlx_status("Sent For SALES Approval");
			rev.setSubmittedby(actor);
			rev.setSubmittedDate(nowStr);
			rev.setCLIENT_NAME(optField(body, "clientName", nonEmptyOr(vp.getCLIENT_NAME(), "NA")));
			rev.setENDCUSTOMERNAME(optField(body, "endCustomerName", nonEmptyOr(vp.getENDCUSTOMERNAME(), "NA")));
			rev.setPRODUCT_SUITNAME(optField(body, "productSuit", nonEmptyOr(vp.getPRODUCT_SUITNAME(), "NA")));
			rev.setPROPOSALTYPE(optField(body, "proposalType", "Manual"));
			rev.setManualAmount(optField(body, "manualAmount", nonEmptyOr(vp.getManualAmount(), "0")));
			rev.setGRAND_TOTAL(optField(body, "grandTotal", nonEmptyOr(vp.getGRAND_TOTAL(), "0")));
			rev.setSInote(optField(body, "siNote", ""));
			rev.setReviseManualProposalVersion(String.valueOf(nextVer));
			rev.setReviseProposalVersion(String.valueOf(nextVer));
			currentSession().save(rev);
			return toReviseManualMap(rev);
		}

		int nextVer = parseIntOrZero(vp.getReviseProposalVersion()) + 1;
		vp.setReviseProposalVersion(String.valueOf(nextVer));
		currentSession().update(vp);

		int revId = nextId(currentSession(), "ReviseProposal", "SR_NO");
		ReviseProposal rev = new ReviseProposal();
		rev.setSR_NO(revId);
		rev.setVlx_id(vp.getVlx_id());
		rev.setVp_id(nonEmptyOr(vp.getVp_id(), String.valueOf(vp.getSR_NO())));
		rev.setVlx_status("Sent For SALES Approval");
		rev.setSubmittedby(actor);
		rev.setSubmittedDate(nowStr);
		rev.setCLIENT_NAME(optField(body, "clientName", nonEmptyOr(vp.getCLIENT_NAME(), "NA")));
		rev.setENDCUSTOMERNAME(optField(body, "endCustomerName", nonEmptyOr(vp.getENDCUSTOMERNAME(), "NA")));
		rev.setPRODUCT_SUITNAME(optField(body, "productSuit", nonEmptyOr(vp.getPRODUCT_SUITNAME(), "NA")));
		rev.setPRODUCT_NAME(optField(body, "productName", nonEmptyOr(vp.getPRODUCT_NAME(), "NA")));
		rev.setPROPOSALTYPE(optField(body, "proposalType", nonEmptyOr(vp.getPROPOSALTYPE(), "Standard")));
		rev.setProposalFor(optField(body, "proposalFor", nonEmptyOr(vp.getProposal_For(), "Direct")));
		rev.setPartnerName(optField(body, "partnerName", nonEmptyOr(vp.getPartner_Name(), "NA")));
		rev.setGRAND_TOTAL(optField(body, "grandTotal", nonEmptyOr(vp.getGRAND_TOTAL(), "0")));
		rev.setSInote(optField(body, "siNote", ""));
		rev.setReviseProposalVersion(String.valueOf(nextVer));
		currentSession().save(rev);
		return toReviseMap(rev);
	}

	public Map<String, Object> smReviewRevision(int id, String kind, Map<String, Object> body, MobileUserClaims user) {
		requireRole(user, "Sales_Manager", "Admin");
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		if ("manual".equalsIgnoreCase(trim(kind))) {
			ReviseManualProposal rev = requireEntity(currentSession(), ReviseManualProposal.class, id,
					"Manual revised proposal not found");
			applyReviseManualSmReview(rev, decision, body, actor, nowStr);
			currentSession().update(rev);
			return toReviseManualMap(rev);
		}
		ReviseProposal rev = requireEntity(currentSession(), ReviseProposal.class, id,
				"Revised proposal not found");
		if ("approve".equals(decision)) {
			rev.setVlx_status("Velox Proposal Approved");
			rev.setCheckedby(actor);
			rev.setCheckedDate(nowStr);
			rev.setSMNote(optField(body, "note", ""));
		} else if ("reject".equals(decision)) {
			rev.setVlx_status("Rejected By Sales Manager");
			rev.setRejectedBySM(actor);
			rev.setRejectedSMDate(nowStr);
			rev.setSMRejectedReason(reqField(body, "reason"));
			rev.setSMNote(optField(body, "note", ""));
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(rev);
		return toReviseMap(rev);
	}

	public Map<String, Object> mdReviewRevision(int id, String kind, Map<String, Object> body, MobileUserClaims user) {
		requireRole(user, "MD", "Admin", "Head_Projects");
		String decision = reqField(body, "decision").toLowerCase(Locale.ROOT);
		String actor = nonEmptyOr(user.getFullname(), user.getUsername());
		String nowStr = LocalDateTime.now().format(DATE_TIME_FMT);

		if ("manual".equalsIgnoreCase(trim(kind))) {
			ReviseManualProposal rev = requireEntity(currentSession(), ReviseManualProposal.class, id,
					"Manual revised proposal not found");
			if ("approve".equals(decision)) {
				rev.setVlx_status("Approved By MD");
				rev.setAuthorizedby(actor);
				rev.setAuthorizedDate(nowStr);
				rev.setMDNote(optField(body, "note", ""));
			} else if ("reject".equals(decision)) {
				rev.setVlx_status("Rejected By MD");
				rev.setRejectedByMD(actor);
				rev.setRejectedMDDate(nowStr);
				rev.setMDRejectedReason(reqField(body, "reason"));
				rev.setMDNote(optField(body, "note", ""));
			} else {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
						"decision must be 'approve' or 'reject'");
			}
			currentSession().update(rev);
			return toReviseManualMap(rev);
		}
		ReviseProposal rev = requireEntity(currentSession(), ReviseProposal.class, id,
				"Revised proposal not found");
		if ("approve".equals(decision)) {
			rev.setVlx_status("Approved By MD");
			rev.setAuthorizedby(actor);
			rev.setAuthorizedDate(nowStr);
			rev.setMDNote(optField(body, "note", ""));
		} else if ("reject".equals(decision)) {
			rev.setVlx_status("Rejected By MD");
			rev.setRejectedByMD(actor);
			rev.setRejectedMDDate(nowStr);
			rev.setMDRejectedReason(reqField(body, "reason"));
			rev.setMDNote(optField(body, "note", ""));
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
		currentSession().update(rev);
		return toReviseMap(rev);
	}

	private static void applyReviseManualSmReview(
			ReviseManualProposal rev, String decision, Map<String, Object> body, String actor, String nowStr) {
		if ("approve".equals(decision)) {
			rev.setVlx_status("Velox Proposal Approved");
			rev.setCheckedby(actor);
			rev.setCheckedDate(nowStr);
			rev.setSMNote(optField(body, "note", ""));
		} else if ("reject".equals(decision)) {
			rev.setVlx_status("Rejected By Sales Manager");
			rev.setRejectedBySM(actor);
			rev.setRejectedSMDate(nowStr);
			rev.setSMRejectedReason(reqField(body, "reason"));
			rev.setSMNote(optField(body, "note", ""));
		} else {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"decision must be 'approve' or 'reject'");
		}
	}

	// -----------------------------------------------------------------------
	// Helpers
	// -----------------------------------------------------------------------

	private String storeFile(MultipartFile file, String prefix) {
		if (file == null || file.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_file", "Non-empty file is required");
		}
		String original = Paths.get(nonEmptyOr(file.getOriginalFilename(), "proposal.pdf")).getFileName().toString();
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
					"Unable to store proposal file");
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
					"Unable to read proposal file");
		}
	}

	private long count(String hql) {
		Object val = currentSession().createQuery(hql).uniqueResult();
		return val instanceof Number ? ((Number) val).longValue() : 0L;
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	static void requireSalesAccess(MobileUserClaims user) {
		String role = trim(user.getRole());
		boolean allowed = "Admin".equalsIgnoreCase(role)
				|| "MD".equalsIgnoreCase(role)
				|| "Sales_Manager".equalsIgnoreCase(role)
				|| "Sales_Initiator".equalsIgnoreCase(role)
				|| "Collection_Manager".equalsIgnoreCase(role)
				|| "Business_Head".equalsIgnoreCase(role)
				|| "Head_Projects".equalsIgnoreCase(role)
				|| "Implementor".equalsIgnoreCase(role)
				|| "Finance".equalsIgnoreCase(role);
		if (!allowed) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Your role is not authorized for Sales & Finance operations");
		}
	}

	static void requireRole(MobileUserClaims user, String... roles) {
		String actual = trim(user.getRole());
		for (String r : roles) {
			if (actual.equalsIgnoreCase(r)) {
				return;
			}
		}
		throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
				"Your role is not authorized for this approval stage");
	}

	private static int parseIntOrZero(String val) {
		if (trim(val).isEmpty()) {
			return 0;
		}
		try {
			return Integer.parseInt(trim(val));
		} catch (NumberFormatException ignored) {
			return 0;
		}
	}

	private static Map<String, Object> toProposalMap(VELOXPROPOSAL vp) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", vp.getSR_NO());
		map.put("vlxId", nonEmptyOr(vp.getVlx_id(), "VP-" + vp.getSR_NO()));
		map.put("vpId", nonEmptyOr(vp.getVp_id(), "NA"));
		map.put("status", nonEmptyOr(vp.getVlx_status(), "NA"));
		map.put("clientName", nonEmptyOr(vp.getCLIENT_NAME(), "NA"));
		map.put("endCustomerName", nonEmptyOr(vp.getENDCUSTOMERNAME(), "NA"));
		map.put("productSuit", nonEmptyOr(vp.getPRODUCT_SUITNAME(), "NA"));
		map.put("productName", nonEmptyOr(vp.getPRODUCT_NAME(), "NA"));
		map.put("proposalType", nonEmptyOr(vp.getPROPOSALTYPE(), "Standard"));
		map.put("proposalFor", nonEmptyOr(vp.getProposal_For(), "Direct"));
		map.put("partnerName", nonEmptyOr(vp.getPartner_Name(), "NA"));
		map.put("contactPerson", nonEmptyOr(vp.getCONTACTPERSON(), "NA"));
		map.put("grandTotal", nonEmptyOr(vp.getGRAND_TOTAL(), "0"));
		map.put("manualAmount", nonEmptyOr(vp.getManualAmount(), ""));
		map.put("poReferenceNo", nonEmptyOr(vp.getPOREFERENCENO(), ""));
		map.put("reviseVersion", nonEmptyOr(vp.getReviseProposalVersion(), "0"));
		map.put("reviseManualVersion", nonEmptyOr(vp.getReviseManualProposalVersion(), "0"));
		map.put("submittedBy", nonEmptyOr(vp.getSubmittedby(), "NA"));
		map.put("submittedDate", nonEmptyOr(vp.getSubmittedDate(), ""));
		map.put("checkedBy", nonEmptyOr(vp.getCheckedby(), ""));
		map.put("checkedDate", nonEmptyOr(vp.getCheckedDate(), ""));
		map.put("authorizedBy", nonEmptyOr(vp.getAuthorizedby(), ""));
		map.put("authorizedDate", nonEmptyOr(vp.getAuthorizedDate(), ""));
		map.put("smNote", nonEmptyOr(vp.getSMNote(), ""));
		map.put("mdNote", nonEmptyOr(vp.getMDNote(), ""));
		map.put("siNote", nonEmptyOr(vp.getSInote(), ""));
		map.put("smRejectedReason", nonEmptyOr(vp.getSMRejectedReason(), ""));
		map.put("mdRejectedReason", nonEmptyOr(vp.getMDRejectedReason(), ""));
		map.put("proposalFile", nonEmptyOr(vp.getVELOX_PROPOSAL_PATH(), ""));
		return map;
	}

	private static Map<String, Object> toReviseMap(ReviseProposal rev) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", rev.getSR_NO());
		map.put("kind", "standard");
		map.put("vlxId", nonEmptyOr(rev.getVlx_id(), "NA"));
		map.put("vpId", nonEmptyOr(rev.getVp_id(), "NA"));
		map.put("status", nonEmptyOr(rev.getVlx_status(), "NA"));
		map.put("clientName", nonEmptyOr(rev.getCLIENT_NAME(), "NA"));
		map.put("endCustomerName", nonEmptyOr(rev.getENDCUSTOMERNAME(), "NA"));
		map.put("productSuit", nonEmptyOr(rev.getPRODUCT_SUITNAME(), "NA"));
		map.put("productName", nonEmptyOr(rev.getPRODUCT_NAME(), "NA"));
		map.put("proposalType", nonEmptyOr(rev.getPROPOSALTYPE(), "Standard"));
		map.put("grandTotal", nonEmptyOr(rev.getGRAND_TOTAL(), "0"));
		map.put("version", nonEmptyOr(rev.getReviseProposalVersion(), "1"));
		map.put("submittedBy", nonEmptyOr(rev.getSubmittedby(), "NA"));
		map.put("submittedDate", nonEmptyOr(rev.getSubmittedDate(), ""));
		map.put("checkedBy", nonEmptyOr(rev.getCheckedby(), ""));
		map.put("authorizedBy", nonEmptyOr(rev.getAuthorizedby(), ""));
		map.put("smNote", nonEmptyOr(rev.getSMNote(), ""));
		map.put("mdNote", nonEmptyOr(rev.getMDNote(), ""));
		map.put("smRejectedReason", nonEmptyOr(rev.getSMRejectedReason(), ""));
		map.put("mdRejectedReason", nonEmptyOr(rev.getMDRejectedReason(), ""));
		return map;
	}

	private static Map<String, Object> toReviseManualMap(ReviseManualProposal rev) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", rev.getSR_NO());
		map.put("kind", "manual");
		map.put("vlxId", nonEmptyOr(rev.getVlx_id(), "NA"));
		map.put("vpId", nonEmptyOr(rev.getVp_id(), "NA"));
		map.put("status", nonEmptyOr(rev.getVlx_status(), "NA"));
		map.put("clientName", nonEmptyOr(rev.getCLIENT_NAME(), "NA"));
		map.put("endCustomerName", nonEmptyOr(rev.getENDCUSTOMERNAME(), "NA"));
		map.put("productSuit", nonEmptyOr(rev.getPRODUCT_SUITNAME(), "NA"));
		map.put("proposalType", nonEmptyOr(rev.getPROPOSALTYPE(), "Manual"));
		map.put("manualAmount", nonEmptyOr(rev.getManualAmount(), "0"));
		map.put("grandTotal", nonEmptyOr(rev.getGRAND_TOTAL(), "0"));
		map.put("version", nonEmptyOr(rev.getReviseManualProposalVersion(), "1"));
		map.put("submittedBy", nonEmptyOr(rev.getSubmittedby(), "NA"));
		map.put("submittedDate", nonEmptyOr(rev.getSubmittedDate(), ""));
		map.put("checkedBy", nonEmptyOr(rev.getCheckedby(), ""));
		map.put("authorizedBy", nonEmptyOr(rev.getAuthorizedby(), ""));
		map.put("smNote", nonEmptyOr(rev.getSMNote(), ""));
		map.put("mdNote", nonEmptyOr(rev.getMDNote(), ""));
		map.put("smRejectedReason", nonEmptyOr(rev.getSMRejectedReason(), ""));
		map.put("mdRejectedReason", nonEmptyOr(rev.getMDRejectedReason(), ""));
		return map;
	}
}
