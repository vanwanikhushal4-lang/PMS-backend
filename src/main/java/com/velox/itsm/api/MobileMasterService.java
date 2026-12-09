package com.velox.itsm.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.hibernate.Query;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.velox.itsm.model.categorymaster;
import com.velox.itsm.model.company_code_master;
import com.velox.itsm.model.companynames;
import com.velox.itsm.model.servicecataloguemaster;
import com.velox.itsm.model.subjectmaster;

/**
 * Provides master dropdown lists from scm7 tables for PMS and Helpdesk mobile forms.
 */
@Service
@Transactional(readOnly = true)
public class MobileMasterService {

	private final SessionFactory sessionFactory;

	public MobileMasterService(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> getPmsOptions(String productSuitFilter) {
		String suiteFilter = trimOrEmpty(productSuitFilter);

		Set<String> customers = new LinkedHashSet<>();
		addNonEmpty(customers, currentSession()
				.createQuery("SELECT DISTINCT Customer_Name FROM ClientMaster ORDER BY Customer_Name ASC")
				.list());
		addNonEmpty(customers, currentSession()
				.createQuery("SELECT DISTINCT CUSTOMERNAME FROM DaywiseTask ORDER BY CUSTOMERNAME ASC")
				.list());

		Set<String> productSuites = new LinkedHashSet<>();
		addNonEmpty(productSuites, currentSession()
				.createQuery("SELECT DISTINCT PRODUCT_SUIT FROM ProductSuit ORDER BY PRODUCT_SUIT ASC")
				.list());
		addNonEmpty(productSuites, currentSession()
				.createQuery("SELECT DISTINCT PRODUCT_SUIT FROM ProductMaster ORDER BY PRODUCT_SUIT ASC")
				.list());

		Set<String> productTools = new LinkedHashSet<>();
		if (suiteFilter.isEmpty()) {
			addNonEmpty(productTools, currentSession()
					.createQuery("SELECT DISTINCT SECURITY_TOOLS FROM Security_Tools_Master ORDER BY SECURITY_TOOLS ASC")
					.list());
			addNonEmpty(productTools, currentSession()
					.createQuery("SELECT DISTINCT SECURITY_SOLTION FROM ProductMaster ORDER BY SECURITY_SOLTION ASC")
					.list());
		} else {
			Query toolQuery = currentSession().createQuery(
					"SELECT DISTINCT SECURITY_SOLTION FROM ProductMaster WHERE LOWER(PRODUCT_SUIT) = :suite "
							+ "ORDER BY SECURITY_SOLTION ASC");
			toolQuery.setParameter("suite", suiteFilter.toLowerCase(Locale.ROOT));
			addNonEmpty(productTools, toolQuery.list());
		}

		Set<String> functions = new LinkedHashSet<>();
		addNonEmpty(functions, currentSession()
				.createQuery("SELECT DISTINCT FUNCTION_NAME FROM FunctionMaster ORDER BY FUNCTION_NAME ASC")
				.list());

		Set<String> responsibilities = new LinkedHashSet<>();
		addNonEmpty(responsibilities, currentSession()
				.createQuery("SELECT DISTINCT Role_Type FROM ResponsibilityMaster ORDER BY Role_Type ASC")
				.list());
		addNonEmpty(responsibilities, currentSession()
				.createQuery("SELECT DISTINCT RESPONSIBILITY FROM DaywiseTask ORDER BY RESPONSIBILITY ASC")
				.list());

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("customers", new ArrayList<>(customers));
		result.put("productSuites", new ArrayList<>(productSuites));
		result.put("productTools", new ArrayList<>(productTools));
		result.put("functions", new ArrayList<>(functions));
		result.put("responsibilities", new ArrayList<>(responsibilities));
		return result;
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> getHelpdeskOptions(
			MobileUserClaims user, String categoryFilter, String subCategory1Filter) {
		String company = trimOrEmpty(user.getCompany());
		String catFilter = trimOrEmpty(categoryFilter);
		String sub1Filter = trimOrEmpty(subCategory1Filter);

		List<categorymaster> catRows;
		if (!company.isEmpty()) {
			Query q = currentSession().createQuery(
					"FROM categorymaster WHERE COMPANY = :company ORDER BY CAT_NAME ASC, SUB_CATEGORY1 ASC");
			q.setParameter("company", company);
			catRows = q.list();
			if (catRows.isEmpty()) {
				catRows = currentSession().createQuery("FROM categorymaster ORDER BY CAT_NAME ASC").list();
			}
		} else {
			catRows = currentSession().createQuery("FROM categorymaster ORDER BY CAT_NAME ASC").list();
		}

		Set<String> categories = new LinkedHashSet<>();
		Set<String> subCategories1 = new LinkedHashSet<>();
		Set<String> subCategories2 = new LinkedHashSet<>();
		List<Map<String, String>> categoryMappings = new ArrayList<>();

		for (categorymaster cm : catRows) {
			String cat = trimOrEmpty(cm.getCAT_NAME());
			String s1 = trimOrEmpty(cm.getSUB_CATEGORY1());
			String s2 = trimOrEmpty(cm.getSUB_CATEGORY2());
			if (!cat.isEmpty() && !"NA".equalsIgnoreCase(cat)) {
				categories.add(cat);
			}
			boolean catMatches = catFilter.isEmpty() || catFilter.equalsIgnoreCase(cat);
			if (catMatches && !s1.isEmpty() && !"NA".equalsIgnoreCase(s1)) {
				subCategories1.add(s1);
			}
			boolean sub1Matches = sub1Filter.isEmpty() || sub1Filter.equalsIgnoreCase(s1);
			if (catMatches && sub1Matches && !s2.isEmpty() && !"NA".equalsIgnoreCase(s2)) {
				subCategories2.add(s2);
			}
			Map<String, String> row = new LinkedHashMap<>();
			row.put("category", cat);
			row.put("subCategory1", s1);
			row.put("subCategory2", s2);
			row.put("priority", trimOrEmpty(cm.getPRIORITY()));
			row.put("severity", trimOrEmpty(cm.getSEVERITY()));
			categoryMappings.add(row);
		}

		Set<String> priorities = queryCompanyOrAll(
				"SELECT DISTINCT PRIORITY FROM prioritymaster WHERE COMPANY = :company ORDER BY PRIORITY ASC",
				"SELECT DISTINCT PRIORITY FROM prioritymaster ORDER BY PRIORITY ASC",
				company);

		Set<String> severities = queryCompanyOrAll(
				"SELECT DISTINCT SEVERITY FROM severitymaster WHERE COMPANY = :company ORDER BY SEVERITY ASC",
				"SELECT DISTINCT SEVERITY FROM severitymaster ORDER BY SEVERITY ASC",
				company);

		Set<String> branches = queryCompanyOrAll(
				"SELECT DISTINCT B_NAME FROM branchmaster WHERE COMPANYNAME = :company ORDER BY B_NAME ASC",
				"SELECT DISTINCT B_NAME FROM branchmaster ORDER BY B_NAME ASC",
				company);

		Set<String> departments = new LinkedHashSet<>();
		addNonEmpty(departments, currentSession()
				.createQuery("SELECT DISTINCT DEPARTMENT FROM departmentnames ORDER BY DEPARTMENT ASC")
				.list());

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("categories", new ArrayList<>(categories));
		result.put("subCategories1", new ArrayList<>(subCategories1));
		result.put("subCategories2", new ArrayList<>(subCategories2));
		result.put("categoryMappings", categoryMappings);
		result.put("priorities", new ArrayList<>(priorities));
		result.put("severities", new ArrayList<>(severities));
		result.put("branches", new ArrayList<>(branches));
		result.put("departments", new ArrayList<>(departments));
		return result;
	}

	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> getCompanies() {
		List<companynames> companies = currentSession()
				.createQuery("FROM companynames ORDER BY C_NAME ASC")
				.list();
		List<company_code_master> codes = currentSession()
				.createQuery("FROM company_code_master ORDER BY COMPANY_NAME ASC")
				.list();
		Map<String, String> codeByName = new LinkedHashMap<>();
		for (company_code_master cc : codes) {
			if (!trimOrEmpty(cc.getCOMPANY_NAME()).isEmpty()) {
				codeByName.put(cc.getCOMPANY_NAME().trim().toLowerCase(Locale.ROOT), trimOrEmpty(cc.getCOMPANY_CODE()));
			}
		}
		List<Map<String, Object>> items = new ArrayList<>();
		for (companynames c : companies) {
			String name = trimOrEmpty(c.getC_NAME());
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("id", c.getC_ID());
			row.put("companyName", name);
			row.put("companyCode", codeByName.getOrDefault(name.toLowerCase(Locale.ROOT), ""));
			items.add(row);
		}
		return items;
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> getOrgOptions(MobileUserClaims user, String companyParam) {
		String company = trimOrEmpty(companyParam).isEmpty() ? trimOrEmpty(user.getCompany()) : trimOrEmpty(companyParam);
		Set<String> branches = queryCompanyOrAll(
				"SELECT DISTINCT B_NAME FROM sitenames WHERE COMPANYNAME = :company ORDER BY B_NAME ASC",
				"SELECT DISTINCT B_NAME FROM sitenames ORDER BY B_NAME ASC",
				company);
		Set<String> designations = queryCompanyOrAll(
				"SELECT DISTINCT DESIGNATION FROM designationmaster WHERE COMPANY = :company ORDER BY DESIGNATION ASC",
				"SELECT DISTINCT DESIGNATION FROM designationmaster ORDER BY DESIGNATION ASC",
				company);
		Set<String> departments = new LinkedHashSet<>();
		addNonEmpty(departments, currentSession()
				.createQuery("SELECT DISTINCT DEPARTMENT FROM departmentnames ORDER BY DEPARTMENT ASC")
				.list());
		Set<String> groups = queryCompanyOrAll(
				"SELECT DISTINCT GROUP_NAME FROM Group_master2 WHERE COMPANY = :company ORDER BY GROUP_NAME ASC",
				"SELECT DISTINCT GROUP_NAME FROM Group_master2 ORDER BY GROUP_NAME ASC",
				company);
		Set<String> requestModes = queryCompanyOrAll(
				"SELECT DISTINCT REQUEST_MODE FROM request_mode_master WHERE COMPANY = :company ORDER BY REQUEST_MODE ASC",
				"SELECT DISTINCT REQUEST_MODE FROM request_mode_master ORDER BY REQUEST_MODE ASC",
				company);

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("company", company);
		result.put("branches", new ArrayList<>(branches));
		result.put("departments", new ArrayList<>(departments));
		result.put("designations", new ArrayList<>(designations));
		result.put("groups", new ArrayList<>(groups));
		result.put("requestModes", new ArrayList<>(requestModes));
		return result;
	}

	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> getSubjects(
			MobileUserClaims user, String category, String subCategory1, String subCategory2) {
		String company = trimOrEmpty(user.getCompany());
		StringBuilder hql = new StringBuilder("FROM subjectmaster WHERE 1=1 ");
		if (!company.isEmpty()) hql.append("AND LOWER(COMPANY) = :company ");
		if (!trimOrEmpty(category).isEmpty()) hql.append("AND LOWER(CAT_NAME) = :cat ");
		if (!trimOrEmpty(subCategory1).isEmpty()) hql.append("AND LOWER(SUB_CATEGORY1) = :sub1 ");
		if (!trimOrEmpty(subCategory2).isEmpty()) hql.append("AND LOWER(SUB_CATEGORY2) = :sub2 ");
		hql.append("ORDER BY SUBJECT ASC");

		Query q = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) q.setParameter("company", company.toLowerCase(Locale.ROOT));
		if (!trimOrEmpty(category).isEmpty()) q.setParameter("cat", category.trim().toLowerCase(Locale.ROOT));
		if (!trimOrEmpty(subCategory1).isEmpty()) q.setParameter("sub1", subCategory1.trim().toLowerCase(Locale.ROOT));
		if (!trimOrEmpty(subCategory2).isEmpty()) q.setParameter("sub2", subCategory2.trim().toLowerCase(Locale.ROOT));

		List<subjectmaster> rows = q.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (subjectmaster s : rows) {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("id", s.getSUB_ID());
			row.put("category", trimOrEmpty(s.getCAT_NAME()));
			row.put("subCategory1", trimOrEmpty(s.getSUB_CATEGORY1()));
			row.put("subCategory2", trimOrEmpty(s.getSUB_CATEGORY2()));
			row.put("subject", trimOrEmpty(s.getSUBJECT()));
			items.add(row);
		}
		return items;
	}

	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> getServiceCatalogue(MobileUserClaims user, String subjectType) {
		String company = trimOrEmpty(user.getCompany());
		String type = trimOrEmpty(subjectType);
		StringBuilder hql = new StringBuilder("FROM servicecataloguemaster WHERE 1=1 ");
		if (!company.isEmpty()) hql.append("AND LOWER(COMPANY) = :company ");
		if (!type.isEmpty()) hql.append("AND LOWER(SUBJECT_TYPE_CHECK) = :type ");
		hql.append("ORDER BY SUBJECT ASC");

		Query q = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) q.setParameter("company", company.toLowerCase(Locale.ROOT));
		if (!type.isEmpty()) q.setParameter("type", type.toLowerCase(Locale.ROOT));

		List<servicecataloguemaster> rows = q.list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (servicecataloguemaster sc : rows) {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("id", sc.getSUB_ID());
			row.put("category", trimOrEmpty(sc.getCAT_NAME()));
			row.put("subCategory1", trimOrEmpty(sc.getSUB_CATEGORY1()));
			row.put("subCategory2", trimOrEmpty(sc.getSUB_CATEGORY2()));
			row.put("subject", trimOrEmpty(sc.getSUBJECT()));
			row.put("priority", trimOrEmpty(sc.getPRIORITY()));
			row.put("severity", trimOrEmpty(sc.getSEVERITY()));
			row.put("serviceRequestType", trimOrEmpty(sc.getSERVICE_REQUEST_TYPE()));
			row.put("groupName", trimOrEmpty(sc.getGROUP_NAME()));
			row.put("approvalLevel", trimOrEmpty(sc.getAPPROVAL_LEVEL()));
			row.put("requestCost", trimOrEmpty(sc.getREQUEST_COST()));
			row.put("subjectType", trimOrEmpty(sc.getSUBJECT_TYPE_CHECK()));
			items.add(row);
		}
		return items;
	}

	@SuppressWarnings("unchecked")
	private Set<String> queryCompanyOrAll(String companyHql, String allHql, String company) {
		Set<String> values = new LinkedHashSet<>();
		if (!company.isEmpty()) {
			Query q = currentSession().createQuery(companyHql);
			q.setParameter("company", company);
			addNonEmpty(values, q.list());
		}
		if (values.isEmpty()) {
			addNonEmpty(values, currentSession().createQuery(allHql).list());
		}
		return values;
	}

	private static void addNonEmpty(Set<String> target, List<?> rows) {
		for (Object row : rows) {
			if (row != null) {
				String s = row.toString().trim();
				if (!s.isEmpty() && !"NA".equalsIgnoreCase(s)) {
					target.add(s);
				}
			}
		}
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	private static String trimOrEmpty(String value) {
		return value == null ? "" : value.trim();
	}
}
