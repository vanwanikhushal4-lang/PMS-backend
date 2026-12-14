package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.h2.jdbcx.JdbcDataSource;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.hibernate5.HibernateTransactionManager;
import org.springframework.orm.hibernate5.LocalSessionFactoryBuilder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.ProjectData;
import com.velox.itsm.model.ProjectKickOfMeeting;
import com.velox.itsm.model.UnderstandingDoc;
import com.velox.itsm.model.loginmaster;
import com.velox.itsm.model.requirementDocument;

class MobileUserTeamDirectoryTest {

	private static final String TEST_SECRET = "ZVXmpqcVL998EIBFXxGYtkpSJDFGFFjco12zP3/JotU=";
	private final ObjectMapper objectMapper = new ObjectMapper();

	private SessionFactory sessions;
	private TransactionTemplate transactions;
	private JdbcTemplate jdbc;
	private JwtService jwtService;
	private MobileUserService userService;
	private MobileDocumentService documentService;
	private MockMvc mockMvc;

	@BeforeEach
	void setup() {
		JdbcDataSource h2 = new JdbcDataSource();
		h2.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
		DataSource dataSource = h2;

		LocalSessionFactoryBuilder builder = new LocalSessionFactoryBuilder(dataSource);
		builder.setProperty("hibernate.dialect", "org.hibernate.dialect.H2Dialect");
		builder.setProperty("hibernate.hbm2ddl.auto", "create-drop");
		builder.addAnnotatedClasses(loginmaster.class, MobileProjectApiState.class,
				MobileTaskApiState.class, DaywiseTask.class, ProjectKickOfMeeting.class,
				ProjectData.class, requirementDocument.class, UnderstandingDoc.class);
		sessions = builder.buildSessionFactory();
		HibernateTransactionManager txManager = new HibernateTransactionManager(sessions);
		txManager.afterPropertiesSet();
		transactions = new TransactionTemplate(txManager);
		jdbc = new JdbcTemplate(dataSource);

		MobileHierarchyResolver hierarchyResolver = new MobileHierarchyResolver();
		MobileOpaqueCursor opaqueCursor = new MobileOpaqueCursor(TEST_SECRET);
		userService = new MobileUserService(sessions, hierarchyResolver, opaqueCursor);
		documentService = new MobileDocumentService(sessions, "target/test-uploads", hierarchyResolver, opaqueCursor);
		jwtService = new JwtService(TEST_SECRET, 60_000L);

		mockMvc = MockMvcBuilders.standaloneSetup(
				new MobileUserController(userService),
				new MobileDocumentController(documentService))
				.setControllerAdvice(new MobileApiExceptionHandler())
				.addInterceptors(new JwtAuthInterceptor(jwtService))
				.build();

		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, DESIGNATION, DEPARTMENT, REPORTING_TO_MANAGER) VALUES"
				+ " (1,'Alpha','md1','Aarav MD','true','MD','MD','Executive',NULL),"
				+ " (17,'Alpha','pm1','Aarohi Patel','true','Project Manager','Project Manager','Marketing','1'),"
				+ " (21,'Alpha','lead_mkt','Sana Roy','true','Team Lead','Team Lead','Marketing','17'),"
				+ " (42,'Alpha','dev_mkt1','Ravi Shah','true','Developer','Analyst','Marketing','21'),"
				+ " (43,'Alpha','dev_mkt2','Neha Verma','true','User','Analyst','Marketing','21'),"
				+ " (60,'Alpha','lead_sales','Karan Sales','true','Team Lead','Team Lead','Sales','17'),"
				+ " (61,'Alpha','dev_sales','Meera Sales','true','User','Executive','Sales','60'),"
				+ " (99,'Beta','md_beta','Beta MD','true','MD','MD','Executive',NULL)");

		transactions.execute(status -> {
			Session s = sessions.getCurrentSession();
			ProjectData pd84 = new ProjectData();
			pd84.setSR_NO(84);
			pd84.setTask_ID("Acme-84");
			pd84.setPROJECTNAME("Marketing Launch");
			pd84.setCUSTOMERNAME("Acme");
			pd84.setFUNCTION_NAME("Marketing");
			pd84.setPRODUCTSUIT("Suite");
			pd84.setPRODUCTTOOL("Campaign");
			pd84.setSUBMITTEDBY("Aarohi Patel");
			s.save(pd84);

			ProjectData pd85 = new ProjectData();
			pd85.setSR_NO(85);
			pd85.setTask_ID("Acme-85");
			pd85.setPROJECTNAME("Sales Push");
			pd85.setCUSTOMERNAME("Acme");
			pd85.setFUNCTION_NAME("Sales");
			pd85.setPRODUCTSUIT("Suite");
			pd85.setPRODUCTTOOL("CRM");
			pd85.setSUBMITTEDBY("Aarav MD");
			s.save(pd85);

			MobileProjectApiState project = new MobileProjectApiState();
			project.setProjectSrNo(84);
			project.setCompany("Alpha");
			project.setProjectManagerLoginId(17);
			project.setTeamLeadLoginId(21);
			project.setRevision(1L);
			project.setCreatedAt(LocalDateTime.now());
			project.setUpdatedAt(LocalDateTime.now());
			s.save(project);

			MobileProjectApiState project85 = new MobileProjectApiState();
			project85.setProjectSrNo(85);
			project85.setCompany("Alpha");
			project85.setProjectManagerLoginId(1);
			project85.setTeamLeadLoginId(60);
			project85.setRevision(1L);
			project85.setCreatedAt(LocalDateTime.now());
			project85.setUpdatedAt(LocalDateTime.now());
			s.save(project85);
			return null;
		});
	}

	@AfterEach
	void tearDown() {
		if (sessions != null) {
			sessions.close();
		}
	}

	@Test
	@SuppressWarnings("unchecked")
	void meTeamEnforcesRoleScopesOmitsTasksAndRejectsCrossActorCursors() throws Exception {
		String mdToken = token("md1", "Aarav MD", "MD", "Alpha");
		String pmToken = token("pm1", "Aarohi Patel", "Project Manager", "Alpha");
		String leadToken = token("lead_mkt", "Sana Roy", "Team Lead", "Alpha");
		String empToken = token("dev_mkt2", "Neha Verma", "User", "Alpha");

		transactions.execute(status -> {
			try {
				// MD gets company-wide active Alpha employees (7), excluding Beta
				mockMvc.perform(get("/api/mobile/users/me/team").header("Authorization", mdToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("company"))
						.andExpect(jsonPath("$.total").value(7))
						.andExpect(jsonPath("$.items.length()").value(7))
						.andExpect(jsonPath("$.items[0].tasks").doesNotExist())
						.andExpect(jsonPath("$.projectId").doesNotExist());

				// PM gets managed teams (17, 21, 42, 43, 60, 61) and contextual MD ancestor (1) with parentId=null
				mockMvc.perform(get("/api/mobile/users/me/team").header("Authorization", pmToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("managed"))
						.andExpect(jsonPath("$.total").value(6))
						.andExpect(jsonPath("$.ancestors[0].id").value(1))
						.andExpect(jsonPath("$.ancestors[0].parentId").doesNotExist());

				// Team Lead (Marketing) sees only Marketing team (21, 42, 43) and contextual PM (17)
				mockMvc.perform(get("/api/mobile/users/me/team").header("Authorization", leadToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("team"))
						.andExpect(jsonPath("$.total").value(3))
						.andExpect(jsonPath("$.ancestors[0].id").value(17))
						.andExpect(jsonPath("$.ancestors[0].parentId").doesNotExist());

				// Regular employee (Neha) sees peers (42, 43) and contextual Team Lead (21)
				mockMvc.perform(get("/api/mobile/users/me/team").header("Authorization", empToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("team"))
						.andExpect(jsonPath("$.total").value(2))
						.andExpect(jsonPath("$.ancestors[0].id").value(21))
						.andExpect(jsonPath("$.ancestors[0].parentId").doesNotExist());
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});

		// Add >30 employees under lead_mkt to verify opaque cursor paging and cross-actor rejection
		for (int id = 200; id < 235; id++) {
			jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, DESIGNATION, DEPARTMENT, REPORTING_TO_MANAGER) "
					+ "VALUES (?, 'Alpha', ?, ?, 'true', 'User', 'Analyst', 'Marketing', '21')",
					id, "mkt_" + id, "Mkt Member " + id);
		}

		transactions.execute(status -> {
			try {
				String page1Body = mockMvc.perform(get("/api/mobile/users/me/team").header("Authorization", leadToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.total").value(38))
						.andExpect(jsonPath("$.items.length()").value(30))
						.andReturn().getResponse().getContentAsString();
				Map<String, Object> page1 = objectMapper.readValue(page1Body, Map.class);
				String cursor = (String) page1.get("nextCursor");
				assertNotNull(cursor);
				assertTrue(cursor.length() >= 12 && cursor.length() <= 128);

				// Page 2 succeeds for the same actor
				String page2Body = mockMvc.perform(get("/api/mobile/users/me/team")
						.param("after", cursor)
						.header("Authorization", leadToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.total").value(38))
						.andExpect(jsonPath("$.items.length()").value(8))
						.andReturn().getResponse().getContentAsString();
				Map<String, Object> page2 = objectMapper.readValue(page2Body, Map.class);
				assertNull(page2.get("nextCursor"));

				// Reusing lead_mkt's cursor as md1 or dev_mkt2 must fail with 400 invalid_cursor
				mockMvc.perform(get("/api/mobile/users/me/team")
						.param("after", cursor)
						.header("Authorization", mdToken))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_cursor"));
				mockMvc.perform(get("/api/mobile/users/me/team")
						.param("after", "tampered-cursor")
						.header("Authorization", leadToken))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_cursor"));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@Test
	@SuppressWarnings("unchecked")
	void getUsersEnforcesMdOnlyCompanyWideRuleAndScopesSearchBeforeReturning() throws Exception {
		String mdToken = token("md1", "Aarav MD", "MD", "Alpha");
		String leadMktToken = token("lead_mkt", "Sana Roy", "Team Lead", "Alpha");
		String empMktToken = token("dev_mkt1", "Ravi Shah", "Developer", "Alpha");

		transactions.execute(status -> {
			try {
				// MD can search and find Sales users across company
				String mdBody = mockMvc.perform(get("/api/mobile/users")
						.param("q", "Meera")
						.header("Authorization", mdToken))
						.andExpect(status().isOk())
						.andReturn().getResponse().getContentAsString();
				List<Map<String, Object>> mdRows = objectMapper.readValue(mdBody, List.class);
				assertEquals(1, mdRows.size());
				assertEquals(61, mdRows.get(0).get("id"));

				// Marketing Team Lead searching for Sales user gets empty list (scoped before search)
				String leadSearchBody = mockMvc.perform(get("/api/mobile/users")
						.param("q", "Meera")
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andReturn().getResponse().getContentAsString();
				List<Map<String, Object>> leadSearchRows = objectMapper.readValue(leadSearchBody, List.class);
				assertTrue(leadSearchRows.isEmpty());

				// Marketing employee gets only own team peers (42, 43)
				String empBody = mockMvc.perform(get("/api/mobile/users")
						.header("Authorization", empMktToken))
						.andExpect(status().isOk())
						.andReturn().getResponse().getContentAsString();
				List<Map<String, Object>> empRows = objectMapper.readValue(empBody, List.class);
				List<Integer> ids = new ArrayList<>();
				for (Map<String, Object> row : empRows) {
					ids.add(((Number) row.get("id")).intValue());
				}
				assertEquals(List.of(43, 42), ids); // Ordered by FULL_NAME ASC (Neha Verma, Ravi Shah)
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@Test
	void kickoffPeopleOptionsAndScheduleEnforceAuthorizedScope() throws Exception {
		String leadMktToken = token("lead_mkt", "Sana Roy", "Team Lead", "Alpha");
		String leadSalesToken = token("lead_sales", "Karan Sales", "Team Lead", "Alpha");

		transactions.execute(status -> {
			try {
				// Marketing lead people-options excludes Sales (60, 61) and Beta (99)
				mockMvc.perform(get("/api/mobile/documents/kickoffs/people-options")
						.param("q", "Meera")
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items.length()").value(0));

				mockMvc.perform(get("/api/mobile/documents/kickoffs/people-options")
						.param("q", "Ravi")
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.items.length()").value(1))
						.andExpect(jsonPath("$.items[0].id").value(42));

				// Attempting to schedule kickoff with out-of-team Sales user or cross-company user returns 403
				mockMvc.perform(post("/api/mobile/documents/kickoffs")
						.header("Authorization", leadMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"date\":\"2026-12-20\",\"poNumber\":\"PO-1\",\"typesMeeting\":\"Online\",\"personInMeeting\":\"Meera Sales\"}"))
						.andExpect(status().isForbidden());

				mockMvc.perform(post("/api/mobile/documents/kickoffs")
						.header("Authorization", leadMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"date\":\"2026-12-20\",\"poNumber\":\"PO-1\",\"typesMeeting\":\"Online\",\"salesManager\":\"Beta MD\"}"))
						.andExpect(status().isForbidden());

				// Scheduling with in-scope teammate succeeds, echoes participantIds, and is hidden from unrelated team
				mockMvc.perform(post("/api/mobile/documents/kickoffs")
						.header("Authorization", leadMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"date\":\"2026-12-20\",\"poNumber\":\"PO-1\",\"typesMeeting\":\"Online\",\"personInMeeting\":\"42\"}"))
						.andExpect(status().isCreated())
						.andExpect(jsonPath("$.participants").value("Ravi Shah"))
						.andExpect(jsonPath("$.participantIds[0]").value(42));

				// Plain User without PMS permission cannot schedule or list kickoff people-options (403)
				String plainUserToken = "Bearer " + jwtService.generateToken(new MobileUserClaims(
						"dev_mkt2", "Neha Verma", "User", "Alpha", "alpha", "User", "HQ", "Eng", "Eng",
						Arrays.asList("Home")));
				mockMvc.perform(get("/api/mobile/documents/kickoffs/people-options")
						.header("Authorization", plainUserToken))
						.andExpect(status().isForbidden());
				mockMvc.perform(post("/api/mobile/documents/kickoffs")
						.header("Authorization", plainUserToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"date\":\"2026-12-20\",\"poNumber\":\"PO-1\",\"typesMeeting\":\"Online\",\"personInMeeting\":\"42\"}"))
						.andExpect(status().isForbidden());

				mockMvc.perform(get("/api/mobile/documents/kickoffs")
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.length()").value(1));

				mockMvc.perform(get("/api/mobile/documents/kickoffs")
						.header("Authorization", leadSalesToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.length()").value(0));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@Test
	@SuppressWarnings("unchecked")
	void documentPeopleOptionsAndAuthoringEnforceProjectScopeRecordMatchAndRoleAccess() throws Exception {
		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, DESIGNATION, DEPARTMENT, REPORTING_TO_MANAGER) VALUES"
				+ " (5,'Alpha','admin_alpha','Alpha Admin','true','Admin','Admin','IT',NULL),"
				+ " (44,'Alpha','dev_mkt_dup','Ravi Shah','true','Developer','QA Analyst','Marketing','21')");

		transactions.execute(status -> {
			Session s = sessions.getCurrentSession();
			requirementDocument rd84 = new requirementDocument();
			rd84.setSR_NO(10);
			rd84.setRd_id("RD-10");
			rd84.setPOnumber("PO-84");
			rd84.setProductSuitName("Suite");
			rd84.setSecurityTool("Campaign");
			rd84.setUserName("Aarohi Patel");
			s.save(rd84);

			requirementDocument rd85 = new requirementDocument();
			rd85.setSR_NO(11);
			rd85.setRd_id("RD-11");
			rd85.setPOnumber("PO-85");
			rd85.setProductSuitName("Suite");
			rd85.setSecurityTool("CRM");
			rd85.setUserName("Aarav MD");
			s.save(rd85);
			return null;
		});

		String mdToken = token("md1", "Aarav MD", "MD", "Alpha");
		String adminToken = token("admin_alpha", "Alpha Admin", "Admin", "Alpha");
		String pmToken = token("pm1", "Aarohi Patel", "Project Manager", "Alpha");
		String leadMktToken = token("lead_mkt", "Sana Roy", "Team Lead", "Alpha");
		String leadSalesToken = token("lead_sales", "Karan Sales", "Team Lead", "Alpha");
		String empMktToken = token("dev_mkt1", "Ravi Shah", "Developer", "Alpha");
		String betaMdToken = token("md_beta", "Beta MD", "MD", "Beta");

		transactions.execute(status -> {
			try {
				// Requirement & Understanding people-options echo projectId, purpose, optional recordId and distinguish duplicate names by id/role
				mockMvc.perform(get("/api/mobile/documents/people-options")
						.param("projectId", "84")
						.param("purpose", "requirement")
						.param("recordId", "10")
						.param("q", "Ravi")
						.header("Authorization", pmToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("project"))
						.andExpect(jsonPath("$.projectId").value(84))
						.andExpect(jsonPath("$.purpose").value("requirement"))
						.andExpect(jsonPath("$.recordId").value(10))
						.andExpect(jsonPath("$.items.length()").value(2))
						.andExpect(jsonPath("$.items[0].id").value(42))
						.andExpect(jsonPath("$.items[0].role").value("Analyst"))
						.andExpect(jsonPath("$.items[1].id").value(44))
						.andExpect(jsonPath("$.items[1].role").value("QA Analyst"));

				mockMvc.perform(get("/api/mobile/documents/people-options")
						.param("projectId", "84")
						.param("purpose", "understanding")
						.header("Authorization", leadMktToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("project"))
						.andExpect(jsonPath("$.projectId").value(84))
						.andExpect(jsonPath("$.purpose").value("understanding"))
						.andExpect(jsonPath("$.recordId").doesNotExist());

				// Admin receives project scope (never company) and MD succeeds
				mockMvc.perform(get("/api/mobile/documents/people-options")
						.param("projectId", "84")
						.param("purpose", "requirement")
						.header("Authorization", adminToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("project"));
				mockMvc.perform(get("/api/mobile/documents/people-options")
						.param("projectId", "84")
						.param("purpose", "requirement")
						.header("Authorization", mdToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.scope").value("project"));

				// Wrong purpose (400), mismatched recordId (400), missing recordId (404)
				mockMvc.perform(get("/api/mobile/documents/people-options")
						.param("projectId", "84")
						.param("purpose", "kickoff")
						.header("Authorization", pmToken))
						.andExpect(status().isBadRequest());
				mockMvc.perform(get("/api/mobile/documents/people-options")
						.param("projectId", "84")
						.param("purpose", "requirement")
						.param("recordId", "11")
						.header("Authorization", pmToken))
						.andExpect(status().isBadRequest());
				mockMvc.perform(get("/api/mobile/documents/people-options")
						.param("projectId", "84")
						.param("purpose", "requirement")
						.param("recordId", "999")
						.header("Authorization", pmToken))
						.andExpect(status().isNotFound());

				// Plain employee, outsider Sales Lead, and cross-company MD are forbidden (403)
				mockMvc.perform(get("/api/mobile/documents/people-options")
						.param("projectId", "84")
						.param("purpose", "requirement")
						.header("Authorization", empMktToken))
						.andExpect(status().isForbidden());
				mockMvc.perform(get("/api/mobile/documents/people-options")
						.param("projectId", "84")
						.param("purpose", "requirement")
						.header("Authorization", leadSalesToken))
						.andExpect(status().isForbidden());
				mockMvc.perform(get("/api/mobile/documents/people-options")
						.param("projectId", "84")
						.param("purpose", "requirement")
						.header("Authorization", betaMdToken))
						.andExpect(status().isForbidden());

				// Document authoring writes validate role, project access, out-of-scope IDs, and duplicate names
				mockMvc.perform(post("/api/mobile/documents/requirements")
						.header("Authorization", empMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectId\":84,\"poNumber\":\"PO-1\",\"productSuit\":\"Suite\",\"securityTool\":\"Campaign\"}"))
						.andExpect(status().isForbidden());

				mockMvc.perform(post("/api/mobile/documents/requirements")
						.header("Authorization", leadMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectId\":84,\"poNumber\":\"PO-1\",\"productSuit\":\"Suite\",\"securityTool\":\"Campaign\",\"productManagerId\":\"61\"}"))
						.andExpect(status().isForbidden());

				mockMvc.perform(post("/api/mobile/documents/understandings")
						.header("Authorization", leadMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectId\":84,\"poNumber\":\"PO-1\",\"productSuite\":\"Suite\",\"securityTool\":\"Campaign\",\"developers\":\"Ravi Shah\"}"))
						.andExpect(status().isBadRequest());

				mockMvc.perform(post("/api/mobile/documents/understandings")
						.header("Authorization", leadMktToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"projectId\":84,\"poNumber\":\"PO-1\",\"productSuite\":\"Suite\",\"securityTool\":\"Campaign\",\"productManagerId\":\"17\",\"teamLeadId\":\"21\",\"developerIds\":[\"44\"]}"))
						.andExpect(status().isCreated())
						.andExpect(jsonPath("$.data.projectId").value(84))
						.andExpect(jsonPath("$.data.productManagerId").value(17))
						.andExpect(jsonPath("$.data.teamLeadId").value(21))
						.andExpect(jsonPath("$.data.developerIds[0]").value(44))
						.andExpect(jsonPath("$.data.developers").value("Ravi Shah"));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	@Test
	@SuppressWarnings("unchecked")
	void rosterSearchFiltersAuthorizedScopeAcrossPagesAndBindsCursor() throws Exception {
		String leadToken = token("lead_mkt", "Sana Roy", "Team Lead", "Alpha");
		for (int id = 200; id < 235; id++) {
			jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE, DESIGNATION, DEPARTMENT, REPORTING_TO_MANAGER) "
					+ "VALUES (?, 'Alpha', ?, ?, 'true', 'User', 'Analyst', 'Marketing', '21')",
					id, "mkt_" + id, "Searchable Member " + id);
		}
		transactions.execute(status -> {
			try {
				String page1Body = mockMvc.perform(get("/api/mobile/users/me/team")
						.param("q", "Searchable")
						.header("Authorization", leadToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.total").value(35))
						.andExpect(jsonPath("$.items.length()").value(30))
						.andReturn().getResponse().getContentAsString();
				String cursor = (String) objectMapper.readValue(page1Body, Map.class).get("nextCursor");
				assertNotNull(cursor);

				mockMvc.perform(get("/api/mobile/users/me/team")
						.param("q", "Searchable")
						.param("after", cursor)
						.header("Authorization", leadToken))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.total").value(35))
						.andExpect(jsonPath("$.items.length()").value(5))
						.andExpect(jsonPath("$.nextCursor").doesNotExist());

				mockMvc.perform(get("/api/mobile/users/me/team")
						.param("q", "Different")
						.param("after", cursor)
						.header("Authorization", leadToken))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_cursor"));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	private String token(String username, String fullname, String role, String company) {
		return "Bearer " + jwtService.generateToken(new MobileUserClaims(
				username, fullname, role, company, "alpha", role, "HQ", "Eng", "Eng",
				Arrays.asList("Home", "PMS")));
	}
}
