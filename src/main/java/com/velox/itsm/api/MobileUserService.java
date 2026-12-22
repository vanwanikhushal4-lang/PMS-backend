package com.velox.itsm.api;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.hibernate.Query;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.velox.itsm.api.MobileHierarchyResolver.DirectoryGraph;
import com.velox.itsm.api.MobileHierarchyResolver.HierarchyPage;
import com.velox.itsm.api.MobileHierarchyResolver.ScopeResult;
import com.velox.itsm.api.MobileOpaqueCursor.CursorBinding;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.loginmaster;
import com.velox.itsm.model.usermaster;

/**
 * User administration and self-profile management backed by scm7 LOGINMASTER.
 */
@Service
@Transactional
public class MobileUserService {

	private static final DateTimeFormatter REG_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
	private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
	private static final Pattern PHONE_PATTERN = Pattern.compile("^[0-9+\\-()\\s]{7,20}$");

	private final SessionFactory sessionFactory;
	private final MobileHierarchyResolver hierarchyResolver;
	private final MobileOpaqueCursor opaqueCursor;

	public MobileUserService(SessionFactory sessionFactory) {
		this(sessionFactory, new MobileHierarchyResolver(), new MobileOpaqueCursor());
	}

	@Autowired
	public MobileUserService(
			SessionFactory sessionFactory,
			MobileHierarchyResolver hierarchyResolver,
			MobileOpaqueCursor opaqueCursor) {
		this.sessionFactory = sessionFactory;
		this.hierarchyResolver = hierarchyResolver;
		this.opaqueCursor = opaqueCursor;
	}

	public Map<String, Object> createUser(MobileCreateUserRequest req, MobileUserClaims actor) {
		requireAdminOrMd(actor);
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"User creation payload is required");
		}

		String username = trimOrEmpty(req.getUsername());
		String password = req.getPassword() == null ? "" : req.getPassword();
		String firstName = trimOrEmpty(req.getFirstName());
		String lastName = trimOrEmpty(req.getLastName());
		String email = trimOrEmpty(req.getEmail());
		String role = trimOrEmpty(req.getRole());

		if (username.isEmpty() || password.isEmpty() || firstName.isEmpty()
				|| email.isEmpty() || role.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"username, password, firstName, email, and role are required");
		}
		if (password.length() < 6) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "weak_password",
					"password must be at least 6 characters");
		}
		if (!EMAIL_PATTERN.matcher(email).matches()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_email",
					"email format is invalid");
		}

		String company = nonEmptyOrDefault(actor.getCompany(),
				nonEmptyOrDefault(req.getCompany(), "Velox Solutions Pvt. Ltd."));

		if (existsDuplicateUser(username, company, role)) {
			throw new MobileApiException(HttpStatus.CONFLICT, "user_exists",
					"A user with this username already exists in the company or role");
		}

		Integer maxLoginId = (Integer) currentSession()
				.createQuery("SELECT MAX(LOGINID) FROM loginmaster")
				.uniqueResult();
		int nextLoginId = maxLoginId == null ? 1 : maxLoginId + 1;

		String branch = nonEmptyOrDefault(req.getBranch(), nonEmptyOrDefault(actor.getBranch(), "NA"));
		String designation = nonEmptyOrDefault(req.getDesignation(), role);
		String fullName = lastName.isEmpty() ? firstName : (firstName + " " + lastName).trim();

		loginmaster lm = new loginmaster();
		lm.setLOGINID(nextLoginId);
		lm.setUSERNAME(username);
		lm.setPASSWORD(password);
		lm.setFULL_NAME(fullName);
		lm.setEMAIL(email);
		lm.setPHONE(nonEmptyOrDefault(req.getPhone(), "NA"));
		lm.setCOMPANY(company);
		lm.setBRANCH(branch);
		lm.setDEPARTMENT(nonEmptyOrDefault(req.getDepartment(), "NA"));
		lm.setSUB_DEPARTMENT(nonEmptyOrDefault(req.getSubDepartment(), "NA"));
		lm.setLOCATION(nonEmptyOrDefault(req.getLocation(), branch));
		lm.setROLE_TYPE(role);
		lm.setLOGIN_TYPE("Non-AD");
		lm.setLOGIN_SCOPE("NA");
		lm.setFIRST_LOGIN("True");
		lm.setDESIGNATION(designation);
		lm.setVIEW_DESIGNATION(designation);
		lm.setGROUP_NAME(nonEmptyOrDefault(req.getGroupName(), "NA"));
		lm.setSIDEBAR_SCOPE(nonEmptyOrDefault(req.getSidebarScope(), "Home,PMS"));
		lm.setGENDER(nonEmptyOrDefault(req.getGender(), "NA"));
		lm.setREGISTRATION_DATE(LocalDate.now().format(REG_DATE_FORMAT));
		String reportingRef = req.getReportingManagerId() != null
				? req.getReportingManagerId()
				: req.getReportingToManager();
		if (reportingRef != null) {
			lm.setREPORTING_TO_MANAGER(MobileReportingLine.resolveReportingManagerIdForSave(
					currentSession(), nextLoginId, company, reportingRef));
		}
		currentSession().save(lm);

		if ("User".equalsIgnoreCase(role)) {
			syncUserMasterIfAbsent(lm);
		}

		return toCreatedUserMap(lm);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listUsers(MobileUserClaims actor, String q, String roleFilter) {
		loginmaster actorAccount = findCurrentManager(actor);
		String company = trimOrEmpty(actorAccount.getCOMPANY());
		String term = trimOrEmpty(q).toLowerCase(Locale.ROOT);
		String role = trimOrEmpty(roleFilter);

		List<loginmaster> companyUsers = currentSession().createQuery(
				"FROM loginmaster WHERE LOWER(COMPANY) = LOWER(:company) ORDER BY FULL_NAME ASC, USERNAME ASC",
				loginmaster.class)
				.setParameter("company", company)
				.list();

		DirectoryGraph graph = hierarchyResolver.buildGraph(company, companyUsers);
		ScopeResult scope = hierarchyResolver.resolveDirectoryScope(
				actorAccount, graph, loadCompanyProjects(company), loadProjectAssigneesByProject(company));

		List<Map<String, Object>> result = new ArrayList<>();
		for (loginmaster lm : companyUsers) {
			if (!scope.memberIds.contains(lm.getLOGINID())) {
				continue;
			}
			if (!role.isEmpty() && !role.equalsIgnoreCase(trimOrEmpty(lm.getROLE_TYPE()))) {
				continue;
			}
			if (!term.isEmpty()) {
				String hay = (trimOrEmpty(lm.getUSERNAME()) + " "
						+ trimOrEmpty(lm.getFULL_NAME()) + " "
						+ trimOrEmpty(lm.getEMAIL()) + " "
						+ trimOrEmpty(lm.getROLE_TYPE()) + " "
						+ trimOrEmpty(lm.getDESIGNATION()) + " "
						+ trimOrEmpty(lm.getDEPARTMENT()) + " "
						+ trimOrEmpty(lm.getBRANCH()) + " "
						+ trimOrEmpty(lm.getGROUP_NAME())).toLowerCase(Locale.ROOT);
				if (!hay.contains(term)) {
					continue;
				}
			}
			result.add(toUserSummaryMap(lm));
		}
		return result;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getMyTeam(MobileUserClaims actor, String afterCursor) {
		return getMyTeam(actor, afterCursor, null);
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getMyTeam(MobileUserClaims actor, String afterCursor, String q) {
		loginmaster actorAccount = findCurrentManager(actor);
		String company = trimOrEmpty(actorAccount.getCOMPANY());

		List<loginmaster> companyUsers = currentSession().createQuery(
				"FROM loginmaster WHERE LOWER(COMPANY) = LOWER(:company) ORDER BY LOGINID ASC",
				loginmaster.class)
				.setParameter("company", company)
				.list();
		DirectoryGraph graph = hierarchyResolver.buildGraph(company, companyUsers);
		ScopeResult scope = hierarchyResolver.resolveDirectoryScope(
				actorAccount, graph, loadCompanyProjects(company), loadProjectAssigneesByProject(company));

		String queryFilter = trimOrEmpty(q);
		CursorBinding binding = CursorBinding.forDirectory(company, actorAccount.getLOGINID(), scope.scope, queryFilter);
		Integer afterId = opaqueCursor.decode(afterCursor, binding);
		HierarchyPage page = hierarchyResolver.paginateHierarchy(
				scope,
				graph,
				afterId,
				MobileHierarchyResolver.DEFAULT_PAGE_SIZE,
				MobileHierarchyResolver.MAX_ANCESTORS,
				queryFilter);

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("scope", page.scope);
		response.put("total", page.total);
		response.put("ancestors", page.ancestors);
		response.put("items", page.items);
		response.put("nextCursor", page.nextLastId == null ? null : opaqueCursor.encode(page.nextLastId, binding));
		return response;
	}

	private List<MobileProjectApiState> loadCompanyProjects(String company) {
		return currentSession().createQuery(
				"FROM MobileProjectApiState WHERE LOWER(company) = LOWER(:company) ORDER BY projectSrNo ASC",
				MobileProjectApiState.class)
				.setParameter("company", company)
				.list();
	}

	@SuppressWarnings("unchecked")
	private Map<Integer, Set<Integer>> loadProjectAssigneesByProject(String company) {
		List<Object[]> rows = currentSession().createQuery(
				"SELECT t.PROJECT_ID, s.assigneeLoginId FROM DaywiseTask t, MobileTaskApiState s "
						+ "WHERE t.SR_NO = s.taskSrNo AND t.PROJECT_ID IS NOT NULL "
						+ "AND LOWER(s.company) = LOWER(:company) AND s.assigneeLoginId IS NOT NULL")
				.setParameter("company", company)
				.list();
		Map<Integer, Set<Integer>> map = new HashMap<>();
		for (Object[] row : rows) {
			Integer projectId = (Integer) row[0];
			Integer assigneeId = (Integer) row[1];
			if (projectId != null && assigneeId != null) {
				map.computeIfAbsent(projectId, k -> new HashSet<>()).add(assigneeId);
			}
		}
		return map;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getDirectReports(
			MobileUserClaims actor, String q, String cursor, int requestedLimit) {
		String company = trimOrEmpty(actor.getCompany());
		String username = trimOrEmpty(actor.getUsername());
		String role = trimOrEmpty(actor.getRole());
		if (company.isEmpty() || username.isEmpty() || role.isEmpty()) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "unauthorized",
					"Authenticated account is missing its company, username, or role");
		}

		loginmaster manager = findCurrentManager(actor);
		String term = trimOrEmpty(q);
		if (term.length() > 100) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"q must be at most 100 characters");
		}
		int limit = Math.max(1, Math.min(requestedLimit, 100));
		Integer afterId = parseReportCursor(cursor);

		List<loginmaster> directory = currentSession().createQuery(
				"FROM loginmaster WHERE COMPANY = :company ORDER BY LOGINID ASC", loginmaster.class)
				.setParameter("company", company).list();
		long directReportCount = 0;
		String filter = term.toLowerCase(Locale.ROOT);
		List<loginmaster> rows = new ArrayList<>(limit + 1);
		for (loginmaster employee : directory) {
			if (!MobileReportingLine.isActive(employee)) continue;
			loginmaster reportManager = MobileReportingLine.resolveManager(employee, directory);
			if (reportManager == null || reportManager.getLOGINID() != manager.getLOGINID()) continue;
			directReportCount++;
			if ((afterId == null || employee.getLOGINID() > afterId)
					&& trimOrEmpty(employee.getFULL_NAME()).toLowerCase(Locale.ROOT).contains(filter)
					&& rows.size() <= limit) {
				rows.add(employee);
			}
		}
		boolean hasMore = rows.size() > limit;
		if (hasMore) {
			rows = rows.subList(0, limit);
		}

		List<Map<String, Object>> employees = new ArrayList<>(rows.size());
		for (loginmaster row : rows) {
			Map<String, Object> employee = new LinkedHashMap<>();
			employee.put("id", row.getLOGINID());
			employee.put("name", nonEmptyOrDefault(row.getFULL_NAME(), ""));
			employee.put("designation", nonEmptyOrDefault(row.getDESIGNATION(), "NA"));
			employee.put("department", nonEmptyOrDefault(row.getDEPARTMENT(), "NA"));
			employees.add(employee);
		}

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("directReportCount", directReportCount);
		response.put("employees", employees);
		response.put("nextCursor", hasMore && !rows.isEmpty()
				? String.valueOf(rows.get(rows.size() - 1).getLOGINID())
				: null);
		return response;
	}

	@SuppressWarnings("unchecked")
	private loginmaster findCurrentManager(MobileUserClaims actor) {
		Query query = currentSession().createQuery(
				"FROM loginmaster WHERE USERNAME = :username AND COMPANY = :company "
						+ "AND LOWER(ROLE_TYPE) = :role AND LOWER(ACTIVE_STATUS) IN ('true', 'active', 'yes', '1') "
						+ "ORDER BY LOGINID ASC");
		query.setParameter("username", trimOrEmpty(actor.getUsername()));
		query.setParameter("company", trimOrEmpty(actor.getCompany()));
		query.setParameter("role", trimOrEmpty(actor.getRole()).toLowerCase(Locale.ROOT));
		query.setMaxResults(2);
		List<loginmaster> accounts = query.list();
		if (accounts.isEmpty()) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "user_not_found",
					"Active employee account not found for the authenticated user");
		}
		if (accounts.size() > 1) {
			throw new MobileApiException(HttpStatus.CONFLICT, "ambiguous_employee",
					"Authenticated account maps to multiple employee records");
		}
		return accounts.get(0);
	}

	private static Integer parseReportCursor(String cursor) {
		String value = trimOrEmpty(cursor);
		if (value.isEmpty()) {
			return null;
		}
		try {
			int id = Integer.parseInt(value);
			if (id < 0) {
				throw new NumberFormatException("negative cursor");
			}
			return id;
		} catch (NumberFormatException ex) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_cursor",
					"cursor must be a non-negative employee ID");
		}
	}

	@Transactional(readOnly = true)
	public Map<String, Object> getOwnProfile(MobileUserClaims user) {
		loginmaster account = requireOwnAccount(user);
		return toProfileMap(account, user.getCompanyCode());
	}

	public Map<String, Object> updateOwnProfile(MobileUpdateProfileRequest req, MobileUserClaims user) {
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"Profile update payload is required");
		}
		loginmaster account = requireOwnAccount(user);

		if (req.getEmail() != null && !trimOrEmpty(req.getEmail()).isEmpty()) {
			String email = trimOrEmpty(req.getEmail());
			if (!EMAIL_PATTERN.matcher(email).matches()) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_email",
						"email format is invalid");
			}
			account.setEMAIL(email);
		}
		if (req.getPhone() != null && !trimOrEmpty(req.getPhone()).isEmpty()) {
			String phone = trimOrEmpty(req.getPhone());
			if (!PHONE_PATTERN.matcher(phone).matches()) {
				throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_phone",
						"phone format is invalid");
			}
			account.setPHONE(phone);
		}
		if (req.getBranch() != null && !trimOrEmpty(req.getBranch()).isEmpty()) {
			account.setBRANCH(trimOrEmpty(req.getBranch()));
		}
		if (req.getLocation() != null && !trimOrEmpty(req.getLocation()).isEmpty()) {
			account.setLOCATION(trimOrEmpty(req.getLocation()));
		}

		currentSession().update(account);
		return toProfileMap(account, user.getCompanyCode());
	}

	@SuppressWarnings("unchecked")
	public MobileUserClaims refreshClaimsFromDb(MobileUserClaims claims) {
		loginmaster account = findAccountOrNull(claims.getUsername(), claims.getCompany());
		if (account == null) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "user_not_found",
					"User account no longer exists");
		}
		return new MobileUserClaims(
				nonEmptyOrDefault(account.getUSERNAME(), claims.getUsername()),
				nonEmptyOrDefault(account.getFULL_NAME(), claims.getFullname()),
				nonEmptyOrDefault(account.getROLE_TYPE(), claims.getRole()),
				nonEmptyOrDefault(account.getCOMPANY(), claims.getCompany()),
				claims.getCompanyCode(),
				nonEmptyOrDefault(account.getDESIGNATION(), claims.getDesignation()),
				nonEmptyOrDefault(account.getBRANCH(), claims.getBranch()),
				nonEmptyOrDefault(account.getDEPARTMENT(), claims.getDepartment()),
				nonEmptyOrDefault(account.getGROUP_NAME(), claims.getGroup()),
				parsePermissions(account.getSIDEBAR_SCOPE()));
	}

	@SuppressWarnings("unchecked")
	private boolean existsDuplicateUser(String username, String company, String role) {
		Query query = currentSession().createQuery(
				"SELECT COUNT(*) FROM loginmaster WHERE "
						+ "(LOWER(USERNAME) = :username AND LOWER(COMPANY) = :company) "
						+ "OR (LOWER(USERNAME) = :username AND LOWER(ROLE_TYPE) = :role)");
		query.setParameter("username", username.toLowerCase(Locale.ROOT));
		query.setParameter("company", company.toLowerCase(Locale.ROOT));
		query.setParameter("role", role.toLowerCase(Locale.ROOT));
		Number count = (Number) query.uniqueResult();
		return count != null && count.longValue() > 0L;
	}

	@SuppressWarnings("unchecked")
	private void syncUserMasterIfAbsent(loginmaster lm) {
		Query check = currentSession().createQuery(
				"SELECT COUNT(*) FROM usermaster WHERE LOWER(USERNAME) = :username AND LOWER(COMPANY) = :company");
		check.setParameter("username", lm.getUSERNAME().toLowerCase(Locale.ROOT));
		check.setParameter("company", lm.getCOMPANY().toLowerCase(Locale.ROOT));
		Number count = (Number) check.uniqueResult();
		if (count != null && count.longValue() > 0L) {
			return;
		}
		Integer maxUserId = (Integer) currentSession()
				.createQuery("SELECT MAX(USERID) FROM usermaster")
				.uniqueResult();
		int nextUserId = maxUserId == null ? 1 : maxUserId + 1;

		usermaster um = new usermaster();
		um.setUSERID(nextUserId);
		um.setUSERNAME(lm.getUSERNAME());
		um.setPASSWORD(lm.getPASSWORD());
		um.setCONFPASS(lm.getPASSWORD());
		um.setMAIL(lm.getEMAIL());
		um.setPHONE(lm.getPHONE());
		um.setNAME(lm.getFULL_NAME());
		um.setCOMPANY(lm.getCOMPANY());
		um.setBRANCH_NAME(lm.getBRANCH());
		um.setDEPARTMENT_NAME(lm.getDEPARTMENT());
		um.setLOGIN_TYPE("Non-AD");
		um.setCATEGORY("NA");
		currentSession().save(um);
	}

	private loginmaster requireOwnAccount(MobileUserClaims user) {
		loginmaster account = findAccountOrNull(user.getUsername(), user.getCompany());
		if (account == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "user_not_found",
					"User account not found");
		}
		return account;
	}

	@SuppressWarnings("unchecked")
	private loginmaster findAccountOrNull(String username, String company) {
		String uname = trimOrEmpty(username);
		String comp = trimOrEmpty(company);
		StringBuilder hql = new StringBuilder("FROM loginmaster WHERE USERNAME = :username ");
		if (!comp.isEmpty()) {
			hql.append("AND COMPANY = :company ");
		}
		Query query = currentSession().createQuery(hql.toString());
		query.setParameter("username", uname);
		if (!comp.isEmpty()) {
			query.setParameter("company", comp);
		}
		query.setMaxResults(1);
		List<loginmaster> rows = query.list();
		return rows.isEmpty() ? null : rows.get(0);
	}

	private static void requireAdminOrMd(MobileUserClaims actor) {
		String role = trimOrEmpty(actor.getRole());
		if (!"Admin".equalsIgnoreCase(role) && !"MD".equalsIgnoreCase(role)) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"Only Admin or MD can create users");
		}
	}

	private static Map<String, Object> toCreatedUserMap(loginmaster lm) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", lm.getLOGINID());
		map.put("username", nonEmptyOrDefault(lm.getUSERNAME(), ""));
		map.put("fullname", nonEmptyOrDefault(lm.getFULL_NAME(), ""));
		map.put("email", nonEmptyOrDefault(lm.getEMAIL(), ""));
		map.put("phone", nonEmptyOrDefault(lm.getPHONE(), "NA"));
		map.put("role", nonEmptyOrDefault(lm.getROLE_TYPE(), ""));
		map.put("company", nonEmptyOrDefault(lm.getCOMPANY(), ""));
		map.put("branch", nonEmptyOrDefault(lm.getBRANCH(), "NA"));
		map.put("department", nonEmptyOrDefault(lm.getDEPARTMENT(), "NA"));
		map.put("designation", nonEmptyOrDefault(lm.getDESIGNATION(), ""));
		String reportingManager = trimOrEmpty(lm.getREPORTING_TO_MANAGER());
		map.put("reportingToManager", reportingManager.isEmpty() ? null : reportingManager);
		return map;
	}

	private static Map<String, Object> toUserSummaryMap(loginmaster lm) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", lm.getLOGINID());
		map.put("username", nonEmptyOrDefault(lm.getUSERNAME(), ""));
		map.put("fullname", nonEmptyOrDefault(lm.getFULL_NAME(), ""));
		map.put("email", nonEmptyOrDefault(lm.getEMAIL(), ""));
		map.put("phone", nonEmptyOrDefault(lm.getPHONE(), "NA"));
		map.put("role", nonEmptyOrDefault(lm.getROLE_TYPE(), ""));
		map.put("designation", nonEmptyOrDefault(lm.getDESIGNATION(), ""));
		map.put("branch", nonEmptyOrDefault(lm.getBRANCH(), "NA"));
		map.put("department", nonEmptyOrDefault(lm.getDEPARTMENT(), "NA"));
		map.put("group", nonEmptyOrDefault(lm.getGROUP_NAME(), "NA"));
		map.put("activeStatus", nonEmptyOrDefault(lm.getACTIVE_STATUS(), "NA"));
		return map;
	}

	private static Map<String, Object> toProfileMap(loginmaster lm, String companyCode) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", lm.getLOGINID());
		map.put("username", nonEmptyOrDefault(lm.getUSERNAME(), ""));
		map.put("fullname", nonEmptyOrDefault(lm.getFULL_NAME(), ""));
		map.put("email", nonEmptyOrDefault(lm.getEMAIL(), ""));
		map.put("phone", nonEmptyOrDefault(lm.getPHONE(), "NA"));
		map.put("role", nonEmptyOrDefault(lm.getROLE_TYPE(), ""));
		map.put("designation", nonEmptyOrDefault(lm.getDESIGNATION(), ""));
		map.put("company", nonEmptyOrDefault(lm.getCOMPANY(), ""));
		map.put("companyCode", nonEmptyOrDefault(companyCode, ""));
		map.put("branch", nonEmptyOrDefault(lm.getBRANCH(), "NA"));
		map.put("department", nonEmptyOrDefault(lm.getDEPARTMENT(), "NA"));
		map.put("location", nonEmptyOrDefault(lm.getLOCATION(), "NA"));
		map.put("group", nonEmptyOrDefault(lm.getGROUP_NAME(), "NA"));
		map.put("permissions", parsePermissions(lm.getSIDEBAR_SCOPE()));
		map.put("registrationDate", nonEmptyOrDefault(lm.getREGISTRATION_DATE(), ""));
		map.put("lastLoginTime", nonEmptyOrDefault(lm.getLast_login_time(), ""));
		return map;
	}

	private static List<String> parsePermissions(String rawScope) {
		List<String> permissions = new ArrayList<>();
		if (rawScope == null || rawScope.trim().isEmpty() || "NA".equalsIgnoreCase(rawScope.trim())) {
			return permissions;
		}
		for (String part : rawScope.split(",")) {
			String trimmed = part.trim();
			if (!trimmed.isEmpty() && !"NA".equalsIgnoreCase(trimmed)) {
				permissions.add(trimmed);
			}
		}
		return permissions;
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	private static String nonEmptyOrDefault(String value, String fallback) {
		return (value == null || value.trim().isEmpty()) ? fallback : value.trim();
	}

	private static String trimOrEmpty(String value) {
		return value == null ? "" : value.trim();
	}
}
