package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.nonEmptyOr;
import static com.velox.itsm.api.MobileApiResponses.requireNonBlank;
import static com.velox.itsm.api.MobileApiResponses.trim;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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

import com.velox.itsm.model.AD_USER_MANAGE;
import com.velox.itsm.model.Deleted_Employees;
import com.velox.itsm.model.TwoFactorAuthenticationType;
import com.velox.itsm.model.loginmaster;
import com.velox.itsm.service.AllMasters;

/**
 * Admin user lifecycle, MFA policy, AD user listing/sync, and dropdown options against scm7 tables.
 */
@Service
@Transactional
public class MobileAdminUserService {

	private static final DateTimeFormatter REG_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

	private static final List<String> ROLE_TYPES = Collections.unmodifiableList(Arrays.asList(
			"Admin", "User", "Employee", "MD", "Head_Projects", "Implementor",
			"Developer", "Tester", "Support", "Support_Manager",
			"Sales_Initiator", "Sales_Manager", "Sales",
			"Account_Manager", "Account", "Collection_Manager",
			"Business_Head", "Manager_Operations", "Manager_Pre_Sales", "HR"));

	private final SessionFactory sessionFactory;
	private final AllMasters allMasters;

	public MobileAdminUserService(SessionFactory sessionFactory, AllMasters allMasters) {
		this.sessionFactory = sessionFactory;
		this.allMasters = allMasters;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listUsers(String companyFilter, String roleFilter, String searchQuery) {
		String company = trim(companyFilter);
		String role = trim(roleFilter);
		String search = trim(searchQuery).toLowerCase(Locale.ROOT);

		StringBuilder hql = new StringBuilder("FROM loginmaster WHERE 1=1 ");
		if (!company.isEmpty()) {
			hql.append("AND LOWER(COMPANY) = :company ");
		}
		if (!role.isEmpty()) {
			hql.append("AND LOWER(ROLE_TYPE) = :role ");
		}
		hql.append("ORDER BY LOGINID DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) {
			query.setParameter("company", company.toLowerCase(Locale.ROOT));
		}
		if (!role.isEmpty()) {
			query.setParameter("role", role.toLowerCase(Locale.ROOT));
		}

		List<loginmaster> rows = query.list();
		List<Map<String, Object>> items = new ArrayList<>();
		for (loginmaster lm : rows) {
			if (!search.isEmpty() && !matchesUser(lm, search)) {
				continue;
			}
			items.add(toUserMap(lm, false));
		}
		return items;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getUser(int loginId) {
		loginmaster lm = requireUserRecord(loginId);
		return toUserMap(lm, true);
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> createUser(MobileAdminUserRequest req) {
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "User payload is required");
		}
		String username = requireNonBlank(req.getUsername(), "username");
		String roleType = requireNonBlank(req.getRoleType(), "roleType");
		String password = req.getPassword() == null ? "" : req.getPassword();
		if (password.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "password is required");
		}
		if (req.getConfirmPassword() != null && !password.equals(req.getConfirmPassword())) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "password_mismatch",
					"password and confirmPassword do not match");
		}
		String company = requireNonBlank(req.getCompany(), "company");
		String fullName = resolveFullName(req, username);

		Query dup = currentSession().createQuery(
				"FROM loginmaster WHERE LOWER(USERNAME) = :username AND LOWER(ROLE_TYPE) = :roleType");
		dup.setParameter("username", username.toLowerCase(Locale.ROOT));
		dup.setParameter("roleType", roleType.toLowerCase(Locale.ROOT));
		dup.setMaxResults(1);
		if (!dup.list().isEmpty()) {
			throw new MobileApiException(HttpStatus.CONFLICT, "duplicate_user",
					"User with this username and roleType already exists");
		}

		int nextId = nextId("loginmaster", "LOGINID");
		loginmaster lm = new loginmaster();
		lm.setLOGINID(nextId);
		lm.setUSERNAME(username);
		lm.setPASSWORD(password);
		lm.setFULL_NAME(fullName);
		lm.setEMAIL(nonEmptyOr(req.getEmail(), ""));
		lm.setPHONE(nonEmptyOr(req.getPhone(), ""));
		lm.setCOMPANY(company);
		lm.setBRANCH(nonEmptyOr(req.getBranch(), "NA"));
		lm.setDEPARTMENT(nonEmptyOr(req.getDepartment(), "NA"));
		lm.setSUB_DEPARTMENT(nonEmptyOr(req.getSubDepartment(), "NA"));
		lm.setLOCATION(nonEmptyOr(req.getLocation(), "NA"));
		lm.setROLE_TYPE(roleType);
		lm.setLEVEL(nonEmptyOr(req.getLevel(), "NA"));
		lm.setDESIGNATION(nonEmptyOr(req.getDesignation(), "NA"));
		lm.setVISIBILITY(nonEmptyOr(req.getVisibility(), "NA"));
		lm.setVIP_LOGIN(nonEmptyOr(req.getVipLogin(), "No"));
		lm.setGENDER(nonEmptyOr(req.getGender(), ""));
		lm.setLOGIN_TYPE("Non-AD");
		lm.setFIRST_LOGIN("True");
		lm.setLOGIN_SCOPE(formatLoginScope(req.getLoginScope()));
		lm.setCATEGORY(joinList(req.getCategories(), "NA"));
		lm.setGROUP_NAME(joinList(req.getGroups(), "NA"));
		lm.setCATEGORY_WITH_COMPANY(nonEmptyOr(req.getCategoryWithCompany(), "NA"));
		lm.setSIDEBAR_SCOPE(joinList(req.getSidebarScopes(), "Home"));
		lm.setREGISTRATION_DATE(LocalDate.now().format(REG_DATE_FORMAT));
		String reportingRef = req.getReportingManagerId() != null
				? req.getReportingManagerId()
				: req.getReportingToManager();
		if (reportingRef != null) {
			lm.setREPORTING_TO_MANAGER(MobileReportingLine.resolveReportingManagerIdForSave(
					currentSession(), lm.getLOGINID(), company, reportingRef));
		}

		currentSession().save(lm);
		return toUserMap(lm, true);
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> updateUser(int loginId, MobileAdminUserRequest req) {
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "User payload is required");
		}
		loginmaster lm = requireUserRecord(loginId);

		if (req.getUsername() != null && !trim(req.getUsername()).isEmpty()) {
			lm.setUSERNAME(trim(req.getUsername()));
		}
		if (req.getFullName() != null || req.getFirstName() != null || req.getLastName() != null) {
			lm.setFULL_NAME(resolveFullName(req, lm.getFULL_NAME()));
		}
		if (req.getEmail() != null) {
			lm.setEMAIL(trim(req.getEmail()));
		}
		if (req.getPhone() != null) {
			lm.setPHONE(trim(req.getPhone()));
		}
		if (req.getCompany() != null && !trim(req.getCompany()).isEmpty()) {
			lm.setCOMPANY(trim(req.getCompany()));
		}
		if (req.getBranch() != null) {
			lm.setBRANCH(nonEmptyOr(req.getBranch(), "NA"));
		}
		if (req.getDepartment() != null) {
			lm.setDEPARTMENT(nonEmptyOr(req.getDepartment(), "NA"));
		}
		if (req.getSubDepartment() != null) {
			lm.setSUB_DEPARTMENT(nonEmptyOr(req.getSubDepartment(), "NA"));
		}
		if (req.getLocation() != null) {
			lm.setLOCATION(nonEmptyOr(req.getLocation(), "NA"));
		}
		if (req.getRoleType() != null && !trim(req.getRoleType()).isEmpty()) {
			lm.setROLE_TYPE(trim(req.getRoleType()));
		}
		if (req.getLevel() != null) {
			lm.setLEVEL(nonEmptyOr(req.getLevel(), "NA"));
		}
		if (req.getDesignation() != null) {
			lm.setDESIGNATION(nonEmptyOr(req.getDesignation(), "NA"));
		}
		if (req.getVisibility() != null) {
			lm.setVISIBILITY(nonEmptyOr(req.getVisibility(), "NA"));
		}
		if (req.getVipLogin() != null) {
			lm.setVIP_LOGIN(nonEmptyOr(req.getVipLogin(), "No"));
		}
		if (req.getGender() != null) {
			lm.setGENDER(trim(req.getGender()));
		}
		if (req.getLoginScope() != null) {
			lm.setLOGIN_SCOPE(formatLoginScope(req.getLoginScope()));
		}
		if (req.getCategories() != null) {
			lm.setCATEGORY(joinList(req.getCategories(), "NA"));
		}
		if (req.getGroups() != null) {
			lm.setGROUP_NAME(joinList(req.getGroups(), "NA"));
		}
		if (req.getCategoryWithCompany() != null) {
			lm.setCATEGORY_WITH_COMPANY(nonEmptyOr(req.getCategoryWithCompany(), "NA"));
		}
		if (req.getSidebarScopes() != null) {
			lm.setSIDEBAR_SCOPE(joinList(req.getSidebarScopes(), "Home"));
		}
		String reportingRef = req.getReportingManagerId() != null
				? req.getReportingManagerId()
				: req.getReportingToManager();
		if (reportingRef != null) {
			lm.setREPORTING_TO_MANAGER(MobileReportingLine.resolveReportingManagerIdForSave(
					currentSession(), lm.getLOGINID(), lm.getCOMPANY(), reportingRef));
		}

		currentSession().update(lm);

		Query adUpdate = currentSession().createQuery(
				"UPDATE AD_USER_MANAGE SET USERTYPE = :roleType WHERE COMPANY = :company AND USERNAME = :username");
		adUpdate.setParameter("roleType", lm.getROLE_TYPE());
		adUpdate.setParameter("company", lm.getCOMPANY());
		adUpdate.setParameter("username", lm.getUSERNAME());
		adUpdate.executeUpdate();

		return toUserMap(lm, true);
	}

	public Map<String, Object> resetPassword(int loginId, String password, String confirmPassword) {
		String pwd = password == null ? "" : password;
		if (pwd.length() < 6) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "weak_password",
					"password must be at least 6 characters");
		}
		if (confirmPassword != null && !pwd.equals(confirmPassword)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "password_mismatch",
					"password and confirmPassword do not match");
		}
		loginmaster lm = requireUserRecord(loginId);
		if (!"Non-AD".equalsIgnoreCase(trim(lm.getLOGIN_TYPE()))) {
			throw new MobileApiException(HttpStatus.CONFLICT, "ad_managed_account",
					"Active Directory account passwords cannot be reset here");
		}
		lm.setPASSWORD(pwd);
		currentSession().update(lm);

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("id", lm.getLOGINID());
		result.put("username", lm.getUSERNAME());
		return result;
	}

	public Map<String, Object> deleteUser(int loginId) {
		loginmaster lm = requireUserRecord(loginId);
		Deleted_Employees archived = archiveUser(lm);
		currentSession().saveOrUpdate(archived);
		currentSession().delete(lm);

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("id", loginId);
		result.put("username", lm.getUSERNAME());
		result.put("archived", true);
		return result;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getUserFormOptions(String company, String branch, String department) {
		String comp = trim(company);
		String br = trim(branch);
		String dept = trim(department);

		List<String> companies = stringList("SELECT DISTINCT COMPANY FROM compositemaster ORDER BY COMPANY ASC");
		if (companies.isEmpty()) {
			companies = stringList("SELECT DISTINCT C_NAME FROM companynames ORDER BY C_NAME ASC");
		}

		List<String> branches;
		List<String> locations;
		List<String> departments;
		List<String> subDepartments;
		List<String> designations;
		List<String> categories;
		List<String> groups;

		if (comp.isEmpty()) {
			branches = stringList("SELECT DISTINCT BRANCH FROM compositemaster ORDER BY BRANCH ASC");
			locations = stringList("SELECT DISTINCT LOCATION FROM compositemaster ORDER BY LOCATION ASC");
			departments = stringList("SELECT DISTINCT DEPARTMENT FROM compositemaster ORDER BY DEPARTMENT ASC");
			subDepartments = stringList("SELECT DISTINCT SUB_DEPARTMENT FROM compositemaster ORDER BY SUB_DEPARTMENT ASC");
			designations = stringList("SELECT DISTINCT DESIGNATION FROM designationmaster ORDER BY DESIGNATION ASC");
			categories = stringList("SELECT DISTINCT CAT_NAME FROM categorymaster ORDER BY CAT_NAME ASC");
			groups = stringList("SELECT DISTINCT GROUP_NAME FROM Group_master2 ORDER BY GROUP_NAME ASC");
		} else {
			branches = stringListParam("SELECT DISTINCT BRANCH FROM compositemaster WHERE COMPANY = :company ORDER BY BRANCH ASC", "company", comp);
			locations = stringListParam("SELECT DISTINCT LOCATION FROM compositemaster WHERE COMPANY = :company ORDER BY LOCATION ASC", "company", comp);

			StringBuilder deptHql = new StringBuilder("SELECT DISTINCT DEPARTMENT FROM compositemaster WHERE COMPANY = :company ");
			if (!br.isEmpty()) {
				deptHql.append("AND BRANCH = :branch ");
			}
			deptHql.append("ORDER BY DEPARTMENT ASC");
			Query dq = currentSession().createQuery(deptHql.toString());
			dq.setParameter("company", comp);
			if (!br.isEmpty()) {
				dq.setParameter("branch", br);
			}
			departments = cleanStrings(dq.list());

			StringBuilder subHql = new StringBuilder("SELECT DISTINCT SUB_DEPARTMENT FROM compositemaster WHERE COMPANY = :company ");
			if (!br.isEmpty()) {
				subHql.append("AND BRANCH = :branch ");
			}
			if (!dept.isEmpty()) {
				subHql.append("AND DEPARTMENT = :department ");
			}
			subHql.append("ORDER BY SUB_DEPARTMENT ASC");
			Query sq = currentSession().createQuery(subHql.toString());
			sq.setParameter("company", comp);
			if (!br.isEmpty()) {
				sq.setParameter("branch", br);
			}
			if (!dept.isEmpty()) {
				sq.setParameter("department", dept);
			}
			subDepartments = cleanStrings(sq.list());

			designations = stringListParam("SELECT DISTINCT DESIGNATION FROM designationmaster WHERE COMPANY = :company ORDER BY DESIGNATION ASC", "company", comp);
			categories = stringListParam("SELECT DISTINCT CAT_NAME FROM categorymaster WHERE COMPANY = :company ORDER BY CAT_NAME ASC", "company", comp);
			groups = stringListParam("SELECT DISTINCT GROUP_NAME FROM Group_master2 WHERE COMPANY = :company ORDER BY GROUP_NAME ASC", "company", comp);
		}

		Map<String, Object> options = new LinkedHashMap<>();
		options.put("roleTypes", ROLE_TYPES);
		options.put("companies", companies);
		options.put("branches", branches);
		options.put("locations", locations);
		options.put("departments", departments);
		options.put("subDepartments", subDepartments);
		options.put("designations", designations);
		options.put("categories", categories);
		options.put("groups", groups);
		return options;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listAdUsers(String companyFilter, String searchQuery) {
		String company = trim(companyFilter);
		String search = trim(searchQuery).toLowerCase(Locale.ROOT);
		StringBuilder hql = new StringBuilder("FROM AD_USER_MANAGE WHERE 1=1 ");
		if (!company.isEmpty()) {
			hql.append("AND LOWER(COMPANY) = :company ");
		}
		hql.append("ORDER BY SR_NO DESC");
		Query query = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) {
			query.setParameter("company", company.toLowerCase(Locale.ROOT));
		}
		List<AD_USER_MANAGE> rows = query.list();
		List<Map<String, Object>> items = new ArrayList<>();
		for (AD_USER_MANAGE ad : rows) {
			if (!search.isEmpty()) {
				String hay = (trim(ad.getUSERNAME()) + " " + trim(ad.getNAME()) + " " + trim(ad.getEMAIL()))
						.toLowerCase(Locale.ROOT);
				if (!hay.contains(search)) {
					continue;
				}
			}
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("id", ad.getSR_NO());
			row.put("username", nonEmptyOr(ad.getUSERNAME(), "NA"));
			row.put("name", nonEmptyOr(ad.getNAME(), "NA"));
			row.put("email", nonEmptyOr(ad.getEMAIL(), ""));
			row.put("phone", nonEmptyOr(ad.getPHONE_NO(), ""));
			row.put("company", nonEmptyOr(ad.getCOMPANY(), "NA"));
			row.put("branch", nonEmptyOr(ad.getB_NAME(), "NA"));
			row.put("department", nonEmptyOr(ad.getDEPT(), "NA"));
			row.put("designation", nonEmptyOr(ad.getDESIGNATION(), "NA"));
			row.put("roleType", nonEmptyOr(ad.getUSERTYPE(), "User"));
			items.add(row);
		}
		return items;
	}

	public Map<String, Object> syncAdUsers(String company) {
		String comp = requireNonBlank(company, "company");
		String result = allMasters.FetchADusers(comp);
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("company", comp);
		data.put("syncResult", nonEmptyOr(result, "NA"));
		return data;
	}

	public Map<String, Object> bulkUploadUsers(MultipartFile file) {
		if (file == null || file.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_file", "A non-empty upload file is required");
		}
		String result = allMasters.saveBulkUploadUserData(file);
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("filename", nonEmptyOr(file.getOriginalFilename(), "upload.xlsx"));
		data.put("uploadResult", nonEmptyOr(result, "fail"));
		return data;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getMfaPolicy() {
		List<TwoFactorAuthenticationType> rows = currentSession()
				.createQuery("FROM TwoFactorAuthenticationType ORDER BY SRNO DESC")
				.setMaxResults(1)
				.list();
		String type = rows.isEmpty() ? "OFF" : nonEmptyOr(rows.get(0).getAuthentication_Type(), "OFF");
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("authenticationType", type);
		return data;
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> updateMfaPolicy(String authenticationType) {
		String type = requireNonBlank(authenticationType, "authenticationType");
		List<TwoFactorAuthenticationType> rows = currentSession()
				.createQuery("FROM TwoFactorAuthenticationType ORDER BY SRNO DESC")
				.setMaxResults(1)
				.list();
		if (rows.isEmpty()) {
			TwoFactorAuthenticationType entity = new TwoFactorAuthenticationType();
			entity.setSRNO(nextId("TwoFactorAuthenticationType", "SRNO"));
			entity.setAuthentication_Type(type);
			currentSession().save(entity);
		} else {
			TwoFactorAuthenticationType entity = rows.get(0);
			entity.setAuthentication_Type(type);
			currentSession().update(entity);
		}
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("authenticationType", type);
		return data;
	}

	private loginmaster requireUserRecord(int loginId) {
		loginmaster lm = currentSession().get(loginmaster.class, loginId);
		if (lm == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "user_not_found", "User account not found");
		}
		return lm;
	}

	private int nextId(String entityName, String idField) {
		Integer maxId = (Integer) currentSession()
				.createQuery("SELECT MAX(" + idField + ") FROM " + entityName)
				.uniqueResult();
		return maxId == null ? 1 : maxId + 1;
	}

	@SuppressWarnings("unchecked")
	private List<String> stringList(String hql) {
		return cleanStrings(currentSession().createQuery(hql).list());
	}

	@SuppressWarnings("unchecked")
	private List<String> stringListParam(String hql, String paramName, String value) {
		Query query = currentSession().createQuery(hql);
		query.setParameter(paramName, value);
		return cleanStrings(query.list());
	}

	private static List<String> cleanStrings(List<?> raw) {
		List<String> out = new ArrayList<>();
		if (raw == null) {
			return out;
		}
		for (Object item : raw) {
			if (item != null) {
				String s = item.toString().trim();
				if (!s.isEmpty() && !"NA".equalsIgnoreCase(s)) {
					out.add(s);
				}
			}
		}
		return out;
	}

	private static boolean matchesUser(loginmaster lm, String lowerSearch) {
		return trim(lm.getUSERNAME()).toLowerCase(Locale.ROOT).contains(lowerSearch)
				|| trim(lm.getFULL_NAME()).toLowerCase(Locale.ROOT).contains(lowerSearch)
				|| trim(lm.getEMAIL()).toLowerCase(Locale.ROOT).contains(lowerSearch)
				|| trim(lm.getROLE_TYPE()).toLowerCase(Locale.ROOT).contains(lowerSearch)
				|| trim(lm.getCOMPANY()).toLowerCase(Locale.ROOT).contains(lowerSearch);
	}

	private static String resolveFullName(MobileAdminUserRequest req, String fallback) {
		String explicit = trim(req.getFullName());
		if (!explicit.isEmpty()) {
			return explicit;
		}
		String combined = (trim(req.getFirstName()) + " " + trim(req.getLastName())).trim();
		return combined.isEmpty() ? fallback : combined;
	}

	private static String joinList(List<String> values, String fallback) {
		if (values == null || values.isEmpty()) {
			return fallback;
		}
		List<String> cleaned = new ArrayList<>();
		for (String v : values) {
			String s = trim(v);
			if (!s.isEmpty()) {
				cleaned.add(s);
			}
		}
		return cleaned.isEmpty() ? fallback : String.join(",", cleaned);
	}

	private static String formatLoginScope(List<String> values) {
		if (values == null || values.isEmpty()) {
			return "NA";
		}
		List<String> cleaned = new ArrayList<>();
		for (String v : values) {
			String s = trim(v);
			if (!s.isEmpty()) {
				cleaned.add(s);
			}
		}
		return cleaned.isEmpty() ? "NA" : String.join("','", cleaned);
	}

	private static List<String> splitTokens(String raw, String separatorRegex) {
		String s = trim(raw);
		if (s.isEmpty() || "NA".equalsIgnoreCase(s)) {
			return Collections.emptyList();
		}
		List<String> out = new ArrayList<>();
		for (String part : s.split(separatorRegex)) {
			String cleaned = part.replace("'", "").trim();
			if (!cleaned.isEmpty() && !"NA".equalsIgnoreCase(cleaned)) {
				out.add(cleaned);
			}
		}
		return out;
	}

	private static Map<String, Object> toUserMap(loginmaster lm, boolean includeScopes) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", lm.getLOGINID());
		map.put("username", nonEmptyOr(lm.getUSERNAME(), ""));
		map.put("fullName", nonEmptyOr(lm.getFULL_NAME(), ""));
		map.put("roleType", nonEmptyOr(lm.getROLE_TYPE(), ""));
		map.put("loginType", nonEmptyOr(lm.getLOGIN_TYPE(), "Non-AD"));
		map.put("company", nonEmptyOr(lm.getCOMPANY(), ""));
		map.put("branch", nonEmptyOr(lm.getBRANCH(), "NA"));
		map.put("department", nonEmptyOr(lm.getDEPARTMENT(), "NA"));
		map.put("subDepartment", nonEmptyOr(lm.getSUB_DEPARTMENT(), "NA"));
		map.put("location", nonEmptyOr(lm.getLOCATION(), "NA"));
		map.put("designation", nonEmptyOr(lm.getDESIGNATION(), "NA"));
		map.put("level", nonEmptyOr(lm.getLEVEL(), "NA"));
		map.put("email", nonEmptyOr(lm.getEMAIL(), ""));
		map.put("phone", nonEmptyOr(lm.getPHONE(), ""));
		map.put("gender", nonEmptyOr(lm.getGENDER(), ""));
		map.put("vipLogin", nonEmptyOr(lm.getVIP_LOGIN(), "No"));
		map.put("visibility", nonEmptyOr(lm.getVISIBILITY(), "NA"));
		map.put("activeStatus", nonEmptyOr(lm.getACTIVE_STATUS(), ""));
		map.put("registrationDate", nonEmptyOr(lm.getREGISTRATION_DATE(), ""));
		String reportingManager = trim(lm.getREPORTING_TO_MANAGER());
		map.put("reportingToManager", reportingManager.isEmpty() ? null : reportingManager);
		if (includeScopes) {
			map.put("loginScope", splitTokens(lm.getLOGIN_SCOPE(), ","));
			map.put("categories", splitTokens(lm.getCATEGORY(), ","));
			map.put("groups", splitTokens(lm.getGROUP_NAME(), ","));
			map.put("sidebarScopes", splitTokens(lm.getSIDEBAR_SCOPE(), ","));
			map.put("categoryWithCompany", nonEmptyOr(lm.getCATEGORY_WITH_COMPANY(), "NA"));
		}
		return map;
	}

	private static Deleted_Employees archiveUser(loginmaster lm) {
		Deleted_Employees del = new Deleted_Employees();
		del.setLOGINID(lm.getLOGINID());
		del.setFULL_NAME(lm.getFULL_NAME());
		del.setUSERNAME(lm.getUSERNAME());
		del.setROLE_TYPE(lm.getROLE_TYPE());
		del.setCOMPANY(lm.getCOMPANY());
		del.setBRANCH(lm.getBRANCH());
		del.setDEPARTMENT(lm.getDEPARTMENT());
		del.setSUB_DEPARTMENT(lm.getSUB_DEPARTMENT());
		del.setLOCATION(lm.getLOCATION());
		del.setPASSWORD(lm.getPASSWORD());
		del.setEMAIL(lm.getEMAIL());
		del.setPHONE(lm.getPHONE());
		del.setLOGIN_TYPE(lm.getLOGIN_TYPE());
		del.setLEVEL(lm.getLEVEL());
		del.setLOGIN_SCOPE(lm.getLOGIN_SCOPE());
		del.setFIRST_LOGIN(lm.getFIRST_LOGIN());
		del.setSECRETKEY(lm.getSECRETKEY());
		del.setOTP(lm.getOTP());
		del.setHEADER_COLOR(lm.getHEADER_COLOR());
		del.setSIDEBAR_COLOR(lm.getSIDEBAR_COLOR());
		del.setSMALL_FONT(lm.getSMALL_FONT());
		del.setVIP_LOGIN(lm.getVIP_LOGIN());
		del.setCATEGORY(lm.getCATEGORY());
		del.setGROUP_NAME(lm.getGROUP_NAME());
		del.setDESIGNATION(lm.getDESIGNATION());
		del.setVISIBILITY(lm.getVISIBILITY());
		del.setREPORTING_TO_MANAGER(lm.getREPORTING_TO_MANAGER());
		del.setCATEGORY_WITH_COMPANY(lm.getCATEGORY_WITH_COMPANY());
		del.setIDTYPE(lm.getIDTYPE());
		del.setSIDEBAR_SCOPE(lm.getSIDEBAR_SCOPE());
		del.setGENDER(lm.getGENDER());
		return del;
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}
}
