package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.nonEmptyOr;
import static com.velox.itsm.api.MobileApiResponses.trim;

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
import org.springframework.web.multipart.MultipartFile;

import com.velox.itsm.model.ClientMaster;
import com.velox.itsm.model.ClientMasterSupport;
import com.velox.itsm.model.ResponsibilityMaster;
import com.velox.itsm.model.TlMaster;
import com.velox.itsm.model.TlMasterSupport;
import com.velox.itsm.model.company_code_master;
import com.velox.itsm.model.companynames;
import com.velox.itsm.model.compositemaster;
import com.velox.itsm.model.departmentnames;
import com.velox.itsm.model.designationmaster;
import com.velox.itsm.model.sitenames;
import com.velox.itsm.service.AllMasters;

/**
 * Admin CRUD service for Organization, Responsibility, Client, and Team Leader masters.
 */
@Service
@Transactional
public class MobileAdminOrgService {

	private final SessionFactory sessionFactory;
	private final AllMasters allMasters;

	public MobileAdminOrgService(SessionFactory sessionFactory, AllMasters allMasters) {
		this.sessionFactory = sessionFactory;
		this.allMasters = allMasters;
	}

	// ---- Companies ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listCompanies() {
		List<companynames> rows = currentSession()
				.createQuery("FROM companynames ORDER BY C_ID DESC")
				.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (companynames c : rows) {
			items.add(toCompanyMap(c));
		}
		return items;
	}

	public Map<String, Object> createCompany(Map<String, Object> body) {
		String name = reqField(body, "companyName");
		String email = optField(body, "companyEmail", "");
		ensureNoDuplicate("FROM companynames WHERE LOWER(C_NAME) = :val", "val", name.toLowerCase(Locale.ROOT),
				"Company already exists");

		companynames c = new companynames();
		c.setC_ID(nextId("companynames", "C_ID"));
		c.setC_NAME(name);
		c.setC_MAIL(email);
		currentSession().save(c);
		return toCompanyMap(c);
	}

	public Map<String, Object> updateCompany(int id, Map<String, Object> body) {
		companynames c = requireEntity(companynames.class, id, "Company not found");
		if (hasField(body, "companyName")) {
			c.setC_NAME(reqField(body, "companyName"));
		}
		if (hasField(body, "companyEmail")) {
			c.setC_MAIL(optField(body, "companyEmail", ""));
		}
		currentSession().update(c);
		return toCompanyMap(c);
	}

	public Map<String, Object> deleteCompany(int id) {
		companynames c = requireEntity(companynames.class, id, "Company not found");
		currentSession().delete(c);
		return deletedId(id);
	}

	// ---- Company Codes ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listCompanyCodes() {
		List<company_code_master> rows = currentSession()
				.createQuery("FROM company_code_master ORDER BY SR_NO DESC")
				.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (company_code_master cc : rows) {
			items.add(toCompanyCodeMap(cc));
		}
		return items;
	}

	public Map<String, Object> createCompanyCode(Map<String, Object> body) {
		String companyName = reqField(body, "companyName");
		String companyCode = reqField(body, "companyCode");
		ensureNoDuplicate("FROM company_code_master WHERE LOWER(COMPANY_CODE) = :val", "val",
				companyCode.toLowerCase(Locale.ROOT), "Company code already exists");

		company_code_master cc = new company_code_master();
		cc.setSR_NO(nextId("company_code_master", "SR_NO"));
		cc.setCOMPANY_NAME(companyName);
		cc.setCOMPANY_CODE(companyCode);
		currentSession().save(cc);
		return toCompanyCodeMap(cc);
	}

	public Map<String, Object> updateCompanyCode(int id, Map<String, Object> body) {
		company_code_master cc = requireEntity(company_code_master.class, id, "Company code not found");
		if (hasField(body, "companyName")) {
			cc.setCOMPANY_NAME(reqField(body, "companyName"));
		}
		if (hasField(body, "companyCode")) {
			cc.setCOMPANY_CODE(reqField(body, "companyCode"));
		}
		currentSession().update(cc);
		return toCompanyCodeMap(cc);
	}

	public Map<String, Object> deleteCompanyCode(int id) {
		company_code_master cc = requireEntity(company_code_master.class, id, "Company code not found");
		currentSession().delete(cc);
		return deletedId(id);
	}

	// ---- Sites / Branches ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listSites(String companyFilter) {
		String company = trim(companyFilter);
		StringBuilder hql = new StringBuilder("FROM sitenames WHERE 1=1 ");
		if (!company.isEmpty()) {
			hql.append("AND LOWER(COMPANYNAME) = :company ");
		}
		hql.append("ORDER BY B_ID DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) {
			query.setParameter("company", company.toLowerCase(Locale.ROOT));
		}
		List<sitenames> rows = query.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (sitenames s : rows) {
			items.add(toSiteMap(s));
		}
		return items;
	}

	public Map<String, Object> createSite(Map<String, Object> body) {
		String companyName = reqField(body, "companyName");
		String branchName = reqField(body, "branchName");

		sitenames s = new sitenames();
		s.setB_ID(nextId("sitenames", "B_ID"));
		s.setCOMPANYNAME(companyName);
		s.setB_NAME(branchName);
		currentSession().save(s);
		return toSiteMap(s);
	}

	public Map<String, Object> updateSite(int id, Map<String, Object> body) {
		sitenames s = requireEntity(sitenames.class, id, "Site/Branch not found");
		if (hasField(body, "companyName")) {
			s.setCOMPANYNAME(reqField(body, "companyName"));
		}
		if (hasField(body, "branchName")) {
			s.setB_NAME(reqField(body, "branchName"));
		}
		currentSession().update(s);
		return toSiteMap(s);
	}

	public Map<String, Object> deleteSite(int id) {
		sitenames s = requireEntity(sitenames.class, id, "Site/Branch not found");
		currentSession().delete(s);
		return deletedId(id);
	}

	// ---- Departments ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listDepartments() {
		List<departmentnames> rows = currentSession()
				.createQuery("FROM departmentnames ORDER BY SR_NO DESC")
				.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (departmentnames d : rows) {
			items.add(toDepartmentMap(d));
		}
		return items;
	}

	public Map<String, Object> createDepartment(Map<String, Object> body) {
		String dept = reqField(body, "department");
		ensureNoDuplicate("FROM departmentnames WHERE LOWER(DEPARTMENT) = :val", "val",
				dept.toLowerCase(Locale.ROOT), "Department already exists");

		departmentnames d = new departmentnames();
		d.setSR_NO(nextId("departmentnames", "SR_NO"));
		d.setDEPARTMENT(dept);
		currentSession().save(d);
		return toDepartmentMap(d);
	}

	public Map<String, Object> updateDepartment(int id, Map<String, Object> body) {
		departmentnames d = requireEntity(departmentnames.class, id, "Department not found");
		if (hasField(body, "department")) {
			d.setDEPARTMENT(reqField(body, "department"));
		}
		currentSession().update(d);
		return toDepartmentMap(d);
	}

	public Map<String, Object> deleteDepartment(int id) {
		departmentnames d = requireEntity(departmentnames.class, id, "Department not found");
		currentSession().delete(d);
		return deletedId(id);
	}

	// ---- Composites ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listComposites(String companyFilter) {
		String company = trim(companyFilter);
		StringBuilder hql = new StringBuilder("FROM compositemaster WHERE 1=1 ");
		if (!company.isEmpty()) {
			hql.append("AND LOWER(COMPANY) = :company ");
		}
		hql.append("ORDER BY PCOM_ID DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) {
			query.setParameter("company", company.toLowerCase(Locale.ROOT));
		}
		List<compositemaster> rows = query.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (compositemaster c : rows) {
			items.add(toCompositeMap(c));
		}
		return items;
	}

	public Map<String, Object> createComposite(Map<String, Object> body) {
		String company = reqField(body, "company");
		String branch = reqField(body, "branch");
		String location = optField(body, "location", "NA");
		String department = reqField(body, "department");
		String subDepartment = optField(body, "subDepartment", "NA");

		compositemaster c = new compositemaster();
		c.setPCOM_ID(nextId("compositemaster", "PCOM_ID"));
		c.setCOMPANY(company);
		c.setBRANCH(branch);
		c.setLOCATION(location);
		c.setDEPARTMENT(department);
		c.setSUB_DEPARTMENT(subDepartment);
		currentSession().save(c);
		return toCompositeMap(c);
	}

	public Map<String, Object> updateComposite(int id, Map<String, Object> body) {
		compositemaster c = requireEntity(compositemaster.class, id, "Composite mapping not found");
		if (hasField(body, "company")) {
			c.setCOMPANY(reqField(body, "company"));
		}
		if (hasField(body, "branch")) {
			c.setBRANCH(reqField(body, "branch"));
		}
		if (hasField(body, "location")) {
			c.setLOCATION(optField(body, "location", "NA"));
		}
		if (hasField(body, "department")) {
			c.setDEPARTMENT(reqField(body, "department"));
		}
		if (hasField(body, "subDepartment")) {
			c.setSUB_DEPARTMENT(optField(body, "subDepartment", "NA"));
		}
		currentSession().update(c);
		return toCompositeMap(c);
	}

	public Map<String, Object> deleteComposite(int id) {
		compositemaster c = requireEntity(compositemaster.class, id, "Composite mapping not found");
		currentSession().delete(c);
		return deletedId(id);
	}

	public Map<String, Object> bulkUploadComposites(MultipartFile file) {
		if (file == null || file.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_file", "A non-empty upload file is required");
		}
		String result = allMasters.saveBulkUploadcomposite(file);
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("filename", nonEmptyOr(file.getOriginalFilename(), "composite.xlsx"));
		data.put("uploadResult", nonEmptyOr(result, "fail"));
		return data;
	}

	// ---- Designations ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listDesignations(String companyFilter) {
		String company = trim(companyFilter);
		StringBuilder hql = new StringBuilder("FROM designationmaster WHERE 1=1 ");
		if (!company.isEmpty()) {
			hql.append("AND LOWER(COMPANY) = :company ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) {
			query.setParameter("company", company.toLowerCase(Locale.ROOT));
		}
		List<designationmaster> rows = query.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (designationmaster d : rows) {
			items.add(toDesignationMap(d));
		}
		return items;
	}

	public Map<String, Object> createDesignation(Map<String, Object> body) {
		String company = reqField(body, "company");
		String designation = reqField(body, "designation");

		designationmaster d = new designationmaster();
		d.setSR_NO(nextId("designationmaster", "SR_NO"));
		d.setCOMPANY(company);
		d.setDESIGNATION(designation);
		currentSession().save(d);
		return toDesignationMap(d);
	}

	public Map<String, Object> updateDesignation(int id, Map<String, Object> body) {
		designationmaster d = requireEntity(designationmaster.class, id, "Designation not found");
		if (hasField(body, "company")) {
			d.setCOMPANY(reqField(body, "company"));
		}
		if (hasField(body, "designation")) {
			d.setDESIGNATION(reqField(body, "designation"));
		}
		currentSession().update(d);
		return toDesignationMap(d);
	}

	public Map<String, Object> deleteDesignation(int id) {
		designationmaster d = requireEntity(designationmaster.class, id, "Designation not found");
		currentSession().delete(d);
		return deletedId(id);
	}

	// ---- Responsibilities ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listResponsibilities(String companyFilter) {
		String company = trim(companyFilter);
		StringBuilder hql = new StringBuilder("FROM ResponsibilityMaster WHERE 1=1 ");
		if (!company.isEmpty()) {
			hql.append("AND LOWER(Company) = :company ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) {
			query.setParameter("company", company.toLowerCase(Locale.ROOT));
		}
		List<ResponsibilityMaster> rows = query.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (ResponsibilityMaster r : rows) {
			items.add(toResponsibilityMap(r));
		}
		return items;
	}

	public Map<String, Object> createResponsibility(Map<String, Object> body) {
		ResponsibilityMaster r = new ResponsibilityMaster();
		r.setSR_NO(nextId("ResponsibilityMaster", "SR_NO"));
		r.setCompany(reqField(body, "company"));
		r.setList_Of_Login(optField(body, "listOfLogin", "NA"));
		r.setRole_Type(reqField(body, "roleType"));
		r.setModule(optField(body, "module", "NA"));
		r.setFunction(optField(body, "function", "NA"));
		r.setCheckerorAuthorizer(optField(body, "checkerOrAuthorizer", "NA"));
		currentSession().save(r);
		return toResponsibilityMap(r);
	}

	public Map<String, Object> updateResponsibility(int id, Map<String, Object> body) {
		ResponsibilityMaster r = requireEntity(ResponsibilityMaster.class, id, "Responsibility not found");
		if (hasField(body, "company")) {
			r.setCompany(reqField(body, "company"));
		}
		if (hasField(body, "listOfLogin")) {
			r.setList_Of_Login(optField(body, "listOfLogin", "NA"));
		}
		if (hasField(body, "roleType")) {
			r.setRole_Type(reqField(body, "roleType"));
		}
		if (hasField(body, "module")) {
			r.setModule(optField(body, "module", "NA"));
		}
		if (hasField(body, "function")) {
			r.setFunction(optField(body, "function", "NA"));
		}
		if (hasField(body, "checkerOrAuthorizer")) {
			r.setCheckerorAuthorizer(optField(body, "checkerOrAuthorizer", "NA"));
		}
		currentSession().update(r);
		return toResponsibilityMap(r);
	}

	public Map<String, Object> deleteResponsibility(int id) {
		ResponsibilityMaster r = requireEntity(ResponsibilityMaster.class, id, "Responsibility not found");
		currentSession().delete(r);
		return deletedId(id);
	}

	// ---- Clients (PMS & Support) ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listClients(boolean support) {
		String entity = support ? "ClientMasterSupport" : "ClientMaster";
		List<?> rows = currentSession().createQuery("FROM " + entity + " ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (Object row : rows) {
			items.add(support ? toSupportClientMap((ClientMasterSupport) row) : toClientMap((ClientMaster) row));
		}
		return items;
	}

	public Map<String, Object> createClient(boolean support, Map<String, Object> body) {
		String customer = reqField(body, "customerName");
		String suite = reqField(body, "productSuite");
		String tool = reqField(body, "productTool");
		String manager = reqField(body, "productManager");
		String fn = optField(body, "functionName", "NA");
		String targetDate = optField(body, "targetDate", "");
		String status = optField(body, "status", "Active");

		if (support) {
			ClientMasterSupport c = new ClientMasterSupport();
			c.setSR_NO(nextId("ClientMasterSupport", "SR_NO"));
			c.setCustomer_Name(customer);
			c.setProduct_Suite(suite);
			c.setProduct_Tool(tool);
			c.setProduct_Manager(manager);
			c.setFunction_name(fn);
			c.setTarget_Date(targetDate);
			c.setStatus(status);
			currentSession().save(c);
			return toSupportClientMap(c);
		}
		ClientMaster c = new ClientMaster();
		c.setSR_NO(nextId("ClientMaster", "SR_NO"));
		c.setCustomer_Name(customer);
		c.setProduct_Suite(suite);
		c.setProduct_Tool(tool);
		c.setProduct_Manager(manager);
		c.setFunction_name(fn);
		c.setTarget_Date(targetDate);
		c.setStatus(status);
		currentSession().save(c);
		return toClientMap(c);
	}

	public Map<String, Object> updateClient(boolean support, int id, Map<String, Object> body) {
		if (support) {
			ClientMasterSupport c = requireEntity(ClientMasterSupport.class, id, "Support client not found");
			if (hasField(body, "customerName")) c.setCustomer_Name(reqField(body, "customerName"));
			if (hasField(body, "productSuite")) c.setProduct_Suite(reqField(body, "productSuite"));
			if (hasField(body, "productTool")) c.setProduct_Tool(reqField(body, "productTool"));
			if (hasField(body, "productManager")) c.setProduct_Manager(reqField(body, "productManager"));
			if (hasField(body, "functionName")) c.setFunction_name(optField(body, "functionName", "NA"));
			if (hasField(body, "targetDate")) c.setTarget_Date(optField(body, "targetDate", ""));
			if (hasField(body, "status")) c.setStatus(optField(body, "status", "Active"));
			currentSession().update(c);
			return toSupportClientMap(c);
		}
		ClientMaster c = requireEntity(ClientMaster.class, id, "Client not found");
		if (hasField(body, "customerName")) c.setCustomer_Name(reqField(body, "customerName"));
		if (hasField(body, "productSuite")) c.setProduct_Suite(reqField(body, "productSuite"));
		if (hasField(body, "productTool")) c.setProduct_Tool(reqField(body, "productTool"));
		if (hasField(body, "productManager")) c.setProduct_Manager(reqField(body, "productManager"));
		if (hasField(body, "functionName")) c.setFunction_name(optField(body, "functionName", "NA"));
		if (hasField(body, "targetDate")) c.setTarget_Date(optField(body, "targetDate", ""));
		if (hasField(body, "status")) c.setStatus(optField(body, "status", "Active"));
		currentSession().update(c);
		return toClientMap(c);
	}

	public Map<String, Object> deleteClient(boolean support, int id) {
		if (support) {
			ClientMasterSupport c = requireEntity(ClientMasterSupport.class, id, "Support client not found");
			currentSession().delete(c);
		} else {
			ClientMaster c = requireEntity(ClientMaster.class, id, "Client not found");
			currentSession().delete(c);
		}
		return deletedId(id);
	}

	// ---- Team Leaders (PMS & Support) ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listTeamLeaders(boolean support) {
		String entity = support ? "TlMasterSupport" : "TlMaster";
		List<?> rows = currentSession().createQuery("FROM " + entity + " ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (Object row : rows) {
			items.add(support ? toSupportTlMap((TlMasterSupport) row) : toTlMap((TlMaster) row));
		}
		return items;
	}

	public Map<String, Object> createTeamLeader(boolean support, Map<String, Object> body) {
		String suite = reqField(body, "productSuite");
		String tool = reqField(body, "productTool");
		String implementer = reqField(body, "implementerName");
		String teamLeader = reqField(body, "teamLeader");
		String developer = reqField(body, "developer");
		String customer = reqField(body, "customerName");

		if (support) {
			TlMasterSupport tl = new TlMasterSupport();
			tl.setSR_NO(nextId("TlMasterSupport", "SR_NO"));
			tl.setPRODUCT_SUIT(suite);
			tl.setSECURITY_SOLTION(tool);
			tl.setImplementerName(implementer);
			tl.setTeam_Leader(teamLeader);
			tl.setDeveloper(developer);
			tl.setCustomer_name(customer);
			currentSession().save(tl);
			return toSupportTlMap(tl);
		}
		TlMaster tl = new TlMaster();
		tl.setSR_NO(nextId("TlMaster", "SR_NO"));
		tl.setPRODUCT_SUIT(suite);
		tl.setSECURITY_SOLTION(tool);
		tl.setImplementerName(implementer);
		tl.setTeam_Leader(teamLeader);
		tl.setDeveloper(developer);
		tl.setCustomer_name(customer);
		currentSession().save(tl);
		return toTlMap(tl);
	}

	public Map<String, Object> updateTeamLeader(boolean support, int id, Map<String, Object> body) {
		if (support) {
			TlMasterSupport tl = requireEntity(TlMasterSupport.class, id, "Support TL mapping not found");
			if (hasField(body, "productSuite")) tl.setPRODUCT_SUIT(reqField(body, "productSuite"));
			if (hasField(body, "productTool")) tl.setSECURITY_SOLTION(reqField(body, "productTool"));
			if (hasField(body, "implementerName")) tl.setImplementerName(reqField(body, "implementerName"));
			if (hasField(body, "teamLeader")) tl.setTeam_Leader(reqField(body, "teamLeader"));
			if (hasField(body, "developer")) tl.setDeveloper(reqField(body, "developer"));
			if (hasField(body, "customerName")) tl.setCustomer_name(reqField(body, "customerName"));
			currentSession().update(tl);
			return toSupportTlMap(tl);
		}
		TlMaster tl = requireEntity(TlMaster.class, id, "TL mapping not found");
		if (hasField(body, "productSuite")) tl.setPRODUCT_SUIT(reqField(body, "productSuite"));
		if (hasField(body, "productTool")) tl.setSECURITY_SOLTION(reqField(body, "productTool"));
		if (hasField(body, "implementerName")) tl.setImplementerName(reqField(body, "implementerName"));
		if (hasField(body, "teamLeader")) tl.setTeam_Leader(reqField(body, "teamLeader"));
		if (hasField(body, "developer")) tl.setDeveloper(reqField(body, "developer"));
		if (hasField(body, "customerName")) tl.setCustomer_name(reqField(body, "customerName"));
		currentSession().update(tl);
		return toTlMap(tl);
	}

	public Map<String, Object> deleteTeamLeader(boolean support, int id) {
		if (support) {
			TlMasterSupport tl = requireEntity(TlMasterSupport.class, id, "Support TL mapping not found");
			currentSession().delete(tl);
		} else {
			TlMaster tl = requireEntity(TlMaster.class, id, "TL mapping not found");
			currentSession().delete(tl);
		}
		return deletedId(id);
	}

	// ---- Helpers ----

	private <T> T requireEntity(Class<T> type, int id, String notFoundMessage) {
		T entity = currentSession().get(type, id);
		if (entity == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "not_found", notFoundMessage);
		}
		return entity;
	}

	private void ensureNoDuplicate(String hql, String paramName, String value, String message) {
		Query query = currentSession().createQuery(hql);
		query.setParameter(paramName, value);
		query.setMaxResults(1);
		if (!query.list().isEmpty()) {
			throw new MobileApiException(HttpStatus.CONFLICT, "duplicate_record", message);
		}
	}

	private int nextId(String entityName, String idField) {
		Integer maxId = (Integer) currentSession()
				.createQuery("SELECT MAX(" + idField + ") FROM " + entityName)
				.uniqueResult();
		return maxId == null ? 1 : maxId + 1;
	}

	private static boolean hasField(Map<String, Object> body, String key) {
		return body != null && body.containsKey(key);
	}

	private static String reqField(Map<String, Object> body, String key) {
		if (body == null || body.get(key) == null || trim(String.valueOf(body.get(key))).isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", key + " is required");
		}
		return trim(String.valueOf(body.get(key)));
	}

	private static String optField(Map<String, Object> body, String key, String fallback) {
		if (body == null || body.get(key) == null) {
			return fallback;
		}
		return nonEmptyOr(String.valueOf(body.get(key)), fallback);
	}

	private static Map<String, Object> deletedId(int id) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", id);
		map.put("deleted", true);
		return map;
	}

	private static Map<String, Object> toCompanyMap(companynames c) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", c.getC_ID());
		map.put("companyName", nonEmptyOr(c.getC_NAME(), ""));
		map.put("companyEmail", nonEmptyOr(c.getC_MAIL(), ""));
		return map;
	}

	private static Map<String, Object> toCompanyCodeMap(company_code_master cc) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", cc.getSR_NO());
		map.put("companyName", nonEmptyOr(cc.getCOMPANY_NAME(), ""));
		map.put("companyCode", nonEmptyOr(cc.getCOMPANY_CODE(), ""));
		return map;
	}

	private static Map<String, Object> toSiteMap(sitenames s) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", s.getB_ID());
		map.put("companyName", nonEmptyOr(s.getCOMPANYNAME(), ""));
		map.put("branchName", nonEmptyOr(s.getB_NAME(), ""));
		return map;
	}

	private static Map<String, Object> toDepartmentMap(departmentnames d) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", d.getSR_NO());
		map.put("department", nonEmptyOr(d.getDEPARTMENT(), ""));
		return map;
	}

	private static Map<String, Object> toCompositeMap(compositemaster c) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", c.getPCOM_ID());
		map.put("company", nonEmptyOr(c.getCOMPANY(), ""));
		map.put("branch", nonEmptyOr(c.getBRANCH(), ""));
		map.put("location", nonEmptyOr(c.getLOCATION(), "NA"));
		map.put("department", nonEmptyOr(c.getDEPARTMENT(), ""));
		map.put("subDepartment", nonEmptyOr(c.getSUB_DEPARTMENT(), "NA"));
		return map;
	}

	private static Map<String, Object> toDesignationMap(designationmaster d) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", d.getSR_NO());
		map.put("company", nonEmptyOr(d.getCOMPANY(), ""));
		map.put("designation", nonEmptyOr(d.getDESIGNATION(), ""));
		return map;
	}

	private static Map<String, Object> toResponsibilityMap(ResponsibilityMaster r) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", r.getSR_NO());
		map.put("company", nonEmptyOr(r.getCompany(), ""));
		map.put("listOfLogin", nonEmptyOr(r.getList_Of_Login(), "NA"));
		map.put("roleType", nonEmptyOr(r.getRole_Type(), ""));
		map.put("module", nonEmptyOr(r.getModule(), "NA"));
		map.put("function", nonEmptyOr(r.getFunction(), "NA"));
		map.put("checkerOrAuthorizer", nonEmptyOr(r.getCheckerorAuthorizer(), "NA"));
		return map;
	}

	private static Map<String, Object> toClientMap(ClientMaster c) {
		return clientFields(c.getSR_NO(), c.getCustomer_Name(), c.getProduct_Suite(),
				c.getProduct_Tool(), c.getProduct_Manager(), c.getFunction_name(),
				c.getTarget_Date(), c.getStatus());
	}

	private static Map<String, Object> toSupportClientMap(ClientMasterSupport c) {
		return clientFields(c.getSR_NO(), c.getCustomer_Name(), c.getProduct_Suite(),
				c.getProduct_Tool(), c.getProduct_Manager(), c.getFunction_name(),
				c.getTarget_Date(), c.getStatus());
	}

	private static Map<String, Object> clientFields(int id, String customer, String suite, String tool,
			String manager, String fn, String targetDate, String status) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", id);
		map.put("customerName", nonEmptyOr(customer, ""));
		map.put("productSuite", nonEmptyOr(suite, ""));
		map.put("productTool", nonEmptyOr(tool, ""));
		map.put("productManager", nonEmptyOr(manager, ""));
		map.put("functionName", nonEmptyOr(fn, "NA"));
		map.put("targetDate", nonEmptyOr(targetDate, ""));
		map.put("status", nonEmptyOr(status, "Active"));
		return map;
	}

	private static Map<String, Object> toTlMap(TlMaster tl) {
		return tlFields(tl.getSR_NO(), tl.getPRODUCT_SUIT(), tl.getSECURITY_SOLTION(),
				tl.getImplementerName(), tl.getTeam_Leader(), tl.getDeveloper(), tl.getCustomer_name());
	}

	private static Map<String, Object> toSupportTlMap(TlMasterSupport tl) {
		return tlFields(tl.getSR_NO(), tl.getPRODUCT_SUIT(), tl.getSECURITY_SOLTION(),
				tl.getImplementerName(), tl.getTeam_Leader(), tl.getDeveloper(), tl.getCustomer_name());
	}

	private static Map<String, Object> tlFields(int id, String suite, String tool,
			String implementer, String teamLeader, String developer, String customer) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", id);
		map.put("productSuite", nonEmptyOr(suite, ""));
		map.put("productTool", nonEmptyOr(tool, ""));
		map.put("implementerName", nonEmptyOr(implementer, ""));
		map.put("teamLeader", nonEmptyOr(teamLeader, ""));
		map.put("developer", nonEmptyOr(developer, ""));
		map.put("customerName", nonEmptyOr(customer, ""));
		return map;
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}
}
