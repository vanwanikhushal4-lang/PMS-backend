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

import com.velox.itsm.model.FunctionMaster;
import com.velox.itsm.model.ModuleMaster;
import com.velox.itsm.model.OtherCost;
import com.velox.itsm.model.PriceMaster;
import com.velox.itsm.model.ProductMaster;
import com.velox.itsm.model.ProductSuit;
import com.velox.itsm.model.ProjectNameMaster;
import com.velox.itsm.model.SOFTWARE;
import com.velox.itsm.model.Security_Tools_Master;
import com.velox.itsm.model.TandCMaster;
import com.velox.itsm.model.UnitMaster;
import com.velox.itsm.model.selfhelpmaster;

/**
 * Admin CRUD service for Product, Pricing, PMS, Software, Terms, and Self-Help catalog masters.
 */
@Service
@Transactional
public class MobileAdminCatalogService {

	private final SessionFactory sessionFactory;

	public MobileAdminCatalogService(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	// ---- Product Suites ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listProductSuites() {
		List<ProductSuit> rows = currentSession().createQuery("FROM ProductSuit ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (ProductSuit ps : rows) {
			items.add(toProductSuiteMap(ps));
		}
		return items;
	}

	public Map<String, Object> createProductSuite(Map<String, Object> body) {
		String name = reqField(body, "productSuite");
		ensureNoDuplicate("FROM ProductSuit WHERE LOWER(PRODUCT_SUIT) = :val", "val",
				name.toLowerCase(Locale.ROOT), "Product suite already exists");
		ProductSuit ps = new ProductSuit();
		ps.setSR_NO(nextId("ProductSuit", "SR_NO"));
		ps.setPRODUCT_SUIT(name);
		ps.setBulkUp_ID(0);
		currentSession().save(ps);
		return toProductSuiteMap(ps);
	}

	public Map<String, Object> updateProductSuite(int id, Map<String, Object> body) {
		ProductSuit ps = requireEntity(ProductSuit.class, id, "Product suite not found");
		if (hasField(body, "productSuite")) {
			ps.setPRODUCT_SUIT(reqField(body, "productSuite"));
		}
		currentSession().update(ps);
		return toProductSuiteMap(ps);
	}

	public Map<String, Object> deleteProductSuite(int id) {
		ProductSuit ps = requireEntity(ProductSuit.class, id, "Product suite not found");
		currentSession().delete(ps);
		return deletedId(id);
	}

	// ---- Security Tools ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listSecurityTools() {
		List<Security_Tools_Master> rows = currentSession()
				.createQuery("FROM Security_Tools_Master ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (Security_Tools_Master st : rows) {
			items.add(toSecurityToolMap(st));
		}
		return items;
	}

	public Map<String, Object> createSecurityTool(Map<String, Object> body) {
		String name = reqField(body, "securityTool");
		ensureNoDuplicate("FROM Security_Tools_Master WHERE LOWER(SECURITY_TOOLS) = :val", "val",
				name.toLowerCase(Locale.ROOT), "Security tool already exists");
		Security_Tools_Master st = new Security_Tools_Master();
		st.setSR_NO(nextId("Security_Tools_Master", "SR_NO"));
		st.setSECURITY_TOOLS(name);
		st.setBulkUp_ID(0);
		currentSession().save(st);
		return toSecurityToolMap(st);
	}

	public Map<String, Object> updateSecurityTool(int id, Map<String, Object> body) {
		Security_Tools_Master st = requireEntity(Security_Tools_Master.class, id, "Security tool not found");
		if (hasField(body, "securityTool")) {
			st.setSECURITY_TOOLS(reqField(body, "securityTool"));
		}
		currentSession().update(st);
		return toSecurityToolMap(st);
	}

	public Map<String, Object> deleteSecurityTool(int id) {
		Security_Tools_Master st = requireEntity(Security_Tools_Master.class, id, "Security tool not found");
		currentSession().delete(st);
		return deletedId(id);
	}

	// ---- Products ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listProducts() {
		List<ProductMaster> rows = currentSession().createQuery("FROM ProductMaster ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (ProductMaster p : rows) {
			items.add(toProductMap(p));
		}
		return items;
	}

	public Map<String, Object> createProduct(Map<String, Object> body) {
		ProductMaster p = new ProductMaster();
		p.setSR_NO(nextId("ProductMaster", "SR_NO"));
		p.setPRODUCT_SUIT(reqField(body, "productSuite"));
		p.setSECURITY_SOLTION(reqField(body, "productTool"));
		p.setUNIT(optField(body, "unit", "NA"));
		p.setSecurity_Tools(optField(body, "securityTools", "NA"));
		p.setQty(optField(body, "qty", "1"));
		p.setImplementerName(optField(body, "implementerName", "NA"));
		p.setBulkUp_ID(0);
		currentSession().save(p);
		return toProductMap(p);
	}

	public Map<String, Object> updateProduct(int id, Map<String, Object> body) {
		ProductMaster p = requireEntity(ProductMaster.class, id, "Product not found");
		if (hasField(body, "productSuite")) p.setPRODUCT_SUIT(reqField(body, "productSuite"));
		if (hasField(body, "productTool")) p.setSECURITY_SOLTION(reqField(body, "productTool"));
		if (hasField(body, "unit")) p.setUNIT(optField(body, "unit", "NA"));
		if (hasField(body, "securityTools")) p.setSecurity_Tools(optField(body, "securityTools", "NA"));
		if (hasField(body, "qty")) p.setQty(optField(body, "qty", "1"));
		if (hasField(body, "implementerName")) p.setImplementerName(optField(body, "implementerName", "NA"));
		currentSession().update(p);
		return toProductMap(p);
	}

	public Map<String, Object> deleteProduct(int id) {
		ProductMaster p = requireEntity(ProductMaster.class, id, "Product not found");
		currentSession().delete(p);
		return deletedId(id);
	}

	// ---- Prices ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listPrices() {
		List<PriceMaster> rows = currentSession().createQuery("FROM PriceMaster ORDER BY Id DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (PriceMaster pm : rows) {
			items.add(toPriceMap(pm));
		}
		return items;
	}

	public Map<String, Object> createPrice(Map<String, Object> body) {
		PriceMaster pm = new PriceMaster();
		pm.setId(nextId("PriceMaster", "Id"));
		pm.setPRODUCT_SUIT(reqField(body, "productSuite"));
		pm.setPRODUCT_NAME(reqField(body, "productName"));
		pm.setPRICE_TYPE(optField(body, "priceType", ""));
		pm.setCLOUD_TYPE(optField(body, "cloudType", ""));
		pm.setAPEXMODE(optField(body, "opexMode", ""));
		pm.setCAPEXMODE(optField(body, "capexMode", ""));
		pm.setPREPECTUAL(optField(body, "perpetual", ""));
		pm.setSUBSCRIPTIONTYPE(optField(body, "subscriptionType", ""));
		pm.setLICENTYPE(optField(body, "licenseType", ""));
		pm.setAMCPRICE(optField(body, "amcPrice", ""));
		pm.setAMCTOTAL(optField(body, "amcTotal", ""));
		currentSession().save(pm);
		return toPriceMap(pm);
	}

	public Map<String, Object> updatePrice(int id, Map<String, Object> body) {
		PriceMaster pm = requireEntity(PriceMaster.class, id, "Price entry not found");
		if (hasField(body, "productSuite")) pm.setPRODUCT_SUIT(reqField(body, "productSuite"));
		if (hasField(body, "productName")) pm.setPRODUCT_NAME(reqField(body, "productName"));
		if (hasField(body, "priceType")) pm.setPRICE_TYPE(optField(body, "priceType", ""));
		if (hasField(body, "cloudType")) pm.setCLOUD_TYPE(optField(body, "cloudType", ""));
		if (hasField(body, "opexMode")) pm.setAPEXMODE(optField(body, "opexMode", ""));
		if (hasField(body, "capexMode")) pm.setCAPEXMODE(optField(body, "capexMode", ""));
		if (hasField(body, "perpetual")) pm.setPREPECTUAL(optField(body, "perpetual", ""));
		if (hasField(body, "subscriptionType")) pm.setSUBSCRIPTIONTYPE(optField(body, "subscriptionType", ""));
		if (hasField(body, "licenseType")) pm.setLICENTYPE(optField(body, "licenseType", ""));
		if (hasField(body, "amcPrice")) pm.setAMCPRICE(optField(body, "amcPrice", ""));
		if (hasField(body, "amcTotal")) pm.setAMCTOTAL(optField(body, "amcTotal", ""));
		currentSession().update(pm);
		return toPriceMap(pm);
	}

	public Map<String, Object> deletePrice(int id) {
		PriceMaster pm = requireEntity(PriceMaster.class, id, "Price entry not found");
		currentSession().delete(pm);
		return deletedId(id);
	}

	// ---- Units ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listUnits() {
		List<UnitMaster> rows = currentSession().createQuery("FROM UnitMaster ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (UnitMaster u : rows) {
			items.add(toUnitMap(u));
		}
		return items;
	}

	public Map<String, Object> createUnit(Map<String, Object> body) {
		String unit = reqField(body, "unit");
		ensureNoDuplicate("FROM UnitMaster WHERE LOWER(Unit) = :val", "val",
				unit.toLowerCase(Locale.ROOT), "Unit already exists");
		UnitMaster u = new UnitMaster();
		u.setSR_NO(nextId("UnitMaster", "SR_NO"));
		u.setUnit(unit);
		currentSession().save(u);
		return toUnitMap(u);
	}

	public Map<String, Object> updateUnit(int id, Map<String, Object> body) {
		UnitMaster u = requireEntity(UnitMaster.class, id, "Unit not found");
		if (hasField(body, "unit")) {
			u.setUnit(reqField(body, "unit"));
		}
		currentSession().update(u);
		return toUnitMap(u);
	}

	public Map<String, Object> deleteUnit(int id) {
		UnitMaster u = requireEntity(UnitMaster.class, id, "Unit not found");
		currentSession().delete(u);
		return deletedId(id);
	}

	// ---- Other Costs ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listOtherCosts() {
		List<OtherCost> rows = currentSession().createQuery("FROM OtherCost ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (OtherCost oc : rows) {
			items.add(toOtherCostMap(oc));
		}
		return items;
	}

	public Map<String, Object> createOtherCost(Map<String, Object> body) {
		OtherCost oc = new OtherCost();
		oc.setSR_NO(nextId("OtherCost", "SR_NO"));
		oc.setENGINEERTYPE(reqField(body, "engineerType"));
		oc.setENGINEERCOST(optField(body, "engineerCost", "0"));
		oc.setIMPLEMENTORCOST(optField(body, "implementorCost", "0"));
		oc.setIMPLEMENTCOST(optField(body, "implementCost", "0"));
		oc.setTYPEPERCENTAGE(optField(body, "typePercentage", "0"));
		oc.setCOSTDATA(optField(body, "costData", ""));
		oc.setTOTALOTHERCOST(optField(body, "totalOtherCost", "0"));
		currentSession().save(oc);
		return toOtherCostMap(oc);
	}

	public Map<String, Object> updateOtherCost(int id, Map<String, Object> body) {
		OtherCost oc = requireEntity(OtherCost.class, id, "Other cost entry not found");
		if (hasField(body, "engineerType")) oc.setENGINEERTYPE(reqField(body, "engineerType"));
		if (hasField(body, "engineerCost")) oc.setENGINEERCOST(optField(body, "engineerCost", "0"));
		if (hasField(body, "implementorCost")) oc.setIMPLEMENTORCOST(optField(body, "implementorCost", "0"));
		if (hasField(body, "implementCost")) oc.setIMPLEMENTCOST(optField(body, "implementCost", "0"));
		if (hasField(body, "typePercentage")) oc.setTYPEPERCENTAGE(optField(body, "typePercentage", "0"));
		if (hasField(body, "costData")) oc.setCOSTDATA(optField(body, "costData", ""));
		if (hasField(body, "totalOtherCost")) oc.setTOTALOTHERCOST(optField(body, "totalOtherCost", "0"));
		currentSession().update(oc);
		return toOtherCostMap(oc);
	}

	public Map<String, Object> deleteOtherCost(int id) {
		OtherCost oc = requireEntity(OtherCost.class, id, "Other cost entry not found");
		currentSession().delete(oc);
		return deletedId(id);
	}

	// ---- Project Name Master ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listProjectNames() {
		List<ProjectNameMaster> rows = currentSession()
				.createQuery("FROM ProjectNameMaster ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (ProjectNameMaster p : rows) {
			items.add(toProjectNameMap(p));
		}
		return items;
	}

	public Map<String, Object> createProjectName(Map<String, Object> body) {
		ProjectNameMaster p = new ProjectNameMaster();
		p.setSR_NO(nextId("ProjectNameMaster", "SR_NO"));
		p.setPRODUCT_SUIT(reqField(body, "productSuite"));
		p.setSECURITY_SOLTION(reqField(body, "productTool"));
		p.setPROJECT_NAME(reqField(body, "projectName"));
		currentSession().save(p);
		return toProjectNameMap(p);
	}

	public Map<String, Object> updateProjectName(int id, Map<String, Object> body) {
		ProjectNameMaster p = requireEntity(ProjectNameMaster.class, id, "Project name entry not found");
		if (hasField(body, "productSuite")) p.setPRODUCT_SUIT(reqField(body, "productSuite"));
		if (hasField(body, "productTool")) p.setSECURITY_SOLTION(reqField(body, "productTool"));
		if (hasField(body, "projectName")) p.setPROJECT_NAME(reqField(body, "projectName"));
		currentSession().update(p);
		return toProjectNameMap(p);
	}

	public Map<String, Object> deleteProjectName(int id) {
		ProjectNameMaster p = requireEntity(ProjectNameMaster.class, id, "Project name entry not found");
		currentSession().delete(p);
		return deletedId(id);
	}

	// ---- Modules & Functions ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listModules() {
		List<ModuleMaster> rows = currentSession().createQuery("FROM ModuleMaster ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (ModuleMaster m : rows) {
			items.add(toModuleMap(m));
		}
		return items;
	}

	public Map<String, Object> createModule(Map<String, Object> body) {
		String module = reqField(body, "module");
		ensureNoDuplicate("FROM ModuleMaster WHERE LOWER(MODULE) = :val", "val",
				module.toLowerCase(Locale.ROOT), "Module already exists");
		ModuleMaster m = new ModuleMaster();
		m.setSR_NO(nextId("ModuleMaster", "SR_NO"));
		m.setMODULE(module);
		currentSession().save(m);
		return toModuleMap(m);
	}

	public Map<String, Object> updateModule(int id, Map<String, Object> body) {
		ModuleMaster m = requireEntity(ModuleMaster.class, id, "Module not found");
		if (hasField(body, "module")) {
			m.setMODULE(reqField(body, "module"));
		}
		currentSession().update(m);
		return toModuleMap(m);
	}

	public Map<String, Object> deleteModule(int id) {
		ModuleMaster m = requireEntity(ModuleMaster.class, id, "Module not found");
		currentSession().delete(m);
		return deletedId(id);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listFunctions() {
		List<FunctionMaster> rows = currentSession().createQuery("FROM FunctionMaster ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (FunctionMaster f : rows) {
			items.add(toFunctionMap(f));
		}
		return items;
	}

	public Map<String, Object> createFunction(Map<String, Object> body) {
		FunctionMaster f = new FunctionMaster();
		f.setSR_NO(nextId("FunctionMaster", "SR_NO"));
		f.setMODULE(reqField(body, "module"));
		f.setFUNCTION_NAME(reqField(body, "functionName"));
		currentSession().save(f);
		return toFunctionMap(f);
	}

	public Map<String, Object> deleteFunction(int id) {
		FunctionMaster f = requireEntity(FunctionMaster.class, id, "Function not found");
		currentSession().delete(f);
		return deletedId(id);
	}

	// ---- Terms & Conditions ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listTermsAndConditions() {
		List<TandCMaster> rows = currentSession().createQuery("FROM TandCMaster ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (TandCMaster tc : rows) {
			items.add(toTandCMap(tc));
		}
		return items;
	}

	public Map<String, Object> createTermsAndConditions(Map<String, Object> body) {
		TandCMaster tc = new TandCMaster();
		tc.setSR_NO(nextId("TandCMaster", "SR_NO"));
		tc.setTandC_Type(reqField(body, "type"));
		tc.setDescription(reqField(body, "description"));
		tc.setADD_Description_RoW(optField(body, "additionalDescription", ""));
		currentSession().save(tc);
		return toTandCMap(tc);
	}

	public Map<String, Object> updateTermsAndConditions(int id, Map<String, Object> body) {
		TandCMaster tc = requireEntity(TandCMaster.class, id, "Terms & Conditions entry not found");
		if (hasField(body, "type")) tc.setTandC_Type(reqField(body, "type"));
		if (hasField(body, "description")) tc.setDescription(reqField(body, "description"));
		if (hasField(body, "additionalDescription")) {
			tc.setADD_Description_RoW(optField(body, "additionalDescription", ""));
		}
		currentSession().update(tc);
		return toTandCMap(tc);
	}

	public Map<String, Object> deleteTermsAndConditions(int id) {
		TandCMaster tc = requireEntity(TandCMaster.class, id, "Terms & Conditions entry not found");
		currentSession().delete(tc);
		return deletedId(id);
	}

	// ---- E-Form Software Master ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listSoftware() {
		List<SOFTWARE> rows = currentSession().createQuery("FROM SOFTWARE ORDER BY SRNO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (SOFTWARE s : rows) {
			items.add(toSoftwareMap(s));
		}
		return items;
	}

	public Map<String, Object> createSoftware(Map<String, Object> body) {
		SOFTWARE s = new SOFTWARE();
		s.setSRNO(nextId("SOFTWARE", "SRNO"));
		s.setS_NAME(reqField(body, "name"));
		s.setS_COST(parseFloat(optField(body, "cost", "0"), "cost"));
		s.setS_PERIOD(optField(body, "period", ""));
		s.setFROM_DATE(optField(body, "fromDate", ""));
		s.setACTIVE_CONDITION(optField(body, "activeCondition", "Active"));
		currentSession().save(s);
		return toSoftwareMap(s);
	}

	public Map<String, Object> updateSoftware(int id, Map<String, Object> body) {
		SOFTWARE s = requireEntity(SOFTWARE.class, id, "Software entry not found");
		if (hasField(body, "name")) s.setS_NAME(reqField(body, "name"));
		if (hasField(body, "cost")) s.setS_COST(parseFloat(optField(body, "cost", "0"), "cost"));
		if (hasField(body, "period")) s.setS_PERIOD(optField(body, "period", ""));
		if (hasField(body, "fromDate")) s.setFROM_DATE(optField(body, "fromDate", ""));
		if (hasField(body, "activeCondition")) s.setACTIVE_CONDITION(optField(body, "activeCondition", "Active"));
		currentSession().update(s);
		return toSoftwareMap(s);
	}

	public Map<String, Object> deleteSoftware(int id) {
		SOFTWARE s = requireEntity(SOFTWARE.class, id, "Software entry not found");
		currentSession().delete(s);
		return deletedId(id);
	}

	// ---- Self-Help Master ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listSelfHelp(String companyFilter) {
		String company = trim(companyFilter);
		StringBuilder hql = new StringBuilder("FROM selfhelpmaster WHERE 1=1 ");
		if (!company.isEmpty()) {
			hql.append("AND LOWER(T_COMPANY) = :company ");
		}
		hql.append("ORDER BY SRNO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) {
			query.setParameter("company", company.toLowerCase(Locale.ROOT));
		}
		List<selfhelpmaster> rows = query.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (selfhelpmaster sh : rows) {
			items.add(toSelfHelpMap(sh));
		}
		return items;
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

	private static Float parseFloat(String raw, String field) {
		try {
			return Float.valueOf(raw);
		} catch (NumberFormatException ex) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					field + " must be a valid number");
		}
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

	private static Map<String, Object> toProductSuiteMap(ProductSuit ps) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", ps.getSR_NO());
		map.put("productSuite", nonEmptyOr(ps.getPRODUCT_SUIT(), ""));
		return map;
	}

	private static Map<String, Object> toSecurityToolMap(Security_Tools_Master st) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", st.getSR_NO());
		map.put("securityTool", nonEmptyOr(st.getSECURITY_TOOLS(), ""));
		return map;
	}

	private static Map<String, Object> toProductMap(ProductMaster p) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", p.getSR_NO());
		map.put("productSuite", nonEmptyOr(p.getPRODUCT_SUIT(), ""));
		map.put("productTool", nonEmptyOr(p.getSECURITY_SOLTION(), ""));
		map.put("unit", nonEmptyOr(p.getUNIT(), "NA"));
		map.put("securityTools", nonEmptyOr(p.getSecurity_Tools(), "NA"));
		map.put("qty", nonEmptyOr(p.getQty(), "1"));
		map.put("implementerName", nonEmptyOr(p.getImplementerName(), "NA"));
		return map;
	}

	private static Map<String, Object> toPriceMap(PriceMaster pm) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", pm.getId());
		map.put("productSuite", nonEmptyOr(pm.getPRODUCT_SUIT(), ""));
		map.put("productName", nonEmptyOr(pm.getPRODUCT_NAME(), ""));
		map.put("priceType", nonEmptyOr(pm.getPRICE_TYPE(), ""));
		map.put("cloudType", nonEmptyOr(pm.getCLOUD_TYPE(), ""));
		map.put("opexMode", nonEmptyOr(pm.getAPEXMODE(), ""));
		map.put("capexMode", nonEmptyOr(pm.getCAPEXMODE(), ""));
		map.put("perpetual", nonEmptyOr(pm.getPREPECTUAL(), ""));
		map.put("subscriptionType", nonEmptyOr(pm.getSUBSCRIPTIONTYPE(), ""));
		map.put("licenseType", nonEmptyOr(pm.getLICENTYPE(), ""));
		map.put("amcPrice", nonEmptyOr(pm.getAMCPRICE(), ""));
		map.put("amcTotal", nonEmptyOr(pm.getAMCTOTAL(), ""));
		return map;
	}

	private static Map<String, Object> toUnitMap(UnitMaster u) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", u.getSR_NO());
		map.put("unit", nonEmptyOr(u.getUnit(), ""));
		return map;
	}

	private static Map<String, Object> toOtherCostMap(OtherCost oc) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", oc.getSR_NO());
		map.put("engineerType", nonEmptyOr(oc.getENGINEERTYPE(), ""));
		map.put("engineerCost", nonEmptyOr(oc.getENGINEERCOST(), "0"));
		map.put("implementorCost", nonEmptyOr(oc.getIMPLEMENTORCOST(), "0"));
		map.put("implementCost", nonEmptyOr(oc.getIMPLEMENTCOST(), "0"));
		map.put("typePercentage", nonEmptyOr(oc.getTYPEPERCENTAGE(), "0"));
		map.put("costData", nonEmptyOr(oc.getCOSTDATA(), ""));
		map.put("totalOtherCost", nonEmptyOr(oc.getTOTALOTHERCOST(), "0"));
		return map;
	}

	private static Map<String, Object> toProjectNameMap(ProjectNameMaster p) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", p.getSR_NO());
		map.put("productSuite", nonEmptyOr(p.getPRODUCT_SUIT(), ""));
		map.put("productTool", nonEmptyOr(p.getSECURITY_SOLTION(), ""));
		map.put("projectName", nonEmptyOr(p.getPROJECT_NAME(), ""));
		return map;
	}

	private static Map<String, Object> toModuleMap(ModuleMaster m) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", m.getSR_NO());
		map.put("module", nonEmptyOr(m.getMODULE(), ""));
		return map;
	}

	private static Map<String, Object> toFunctionMap(FunctionMaster f) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", f.getSR_NO());
		map.put("module", nonEmptyOr(f.getMODULE(), ""));
		map.put("functionName", nonEmptyOr(f.getFUNCTION_NAME(), ""));
		return map;
	}

	private static Map<String, Object> toTandCMap(TandCMaster tc) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", tc.getSR_NO());
		map.put("type", nonEmptyOr(tc.getTandC_Type(), ""));
		map.put("description", nonEmptyOr(tc.getDescription(), ""));
		map.put("additionalDescription", nonEmptyOr(tc.getADD_Description_RoW(), ""));
		return map;
	}

	private static Map<String, Object> toSoftwareMap(SOFTWARE s) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", s.getSRNO());
		map.put("name", nonEmptyOr(s.getS_NAME(), ""));
		map.put("cost", s.getS_COST() == null ? 0f : s.getS_COST());
		map.put("period", nonEmptyOr(s.getS_PERIOD(), ""));
		map.put("fromDate", nonEmptyOr(s.getFROM_DATE(), ""));
		map.put("activeCondition", nonEmptyOr(s.getACTIVE_CONDITION(), ""));
		return map;
	}

	private static Map<String, Object> toSelfHelpMap(selfhelpmaster sh) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", sh.getSRNO());
		map.put("name", nonEmptyOr(sh.getNAME(), ""));
		map.put("category", nonEmptyOr(sh.getCATEGORY(), ""));
		map.put("platform", nonEmptyOr(sh.getPLATFORM(), ""));
		map.put("company", nonEmptyOr(sh.getT_COMPANY(), ""));
		map.put("branch", nonEmptyOr(sh.getT_BRANCH(), ""));
		map.put("department", nonEmptyOr(sh.getT_DEPARTMENT(), ""));
		map.put("uploadedBy", nonEmptyOr(sh.getUPLOADED_BY(), ""));
		map.put("uploadDate", nonEmptyOr(sh.getUPLOAD_DATE(), ""));
		map.put("downloadCount", sh.getDOWNLOAD_COUNTER());
		map.put("description", nonEmptyOr(sh.getDESCRIPTION(), ""));
		map.put("attachment", nonEmptyOr(sh.getATTACH_NAME(), ""));
		return map;
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}
}
