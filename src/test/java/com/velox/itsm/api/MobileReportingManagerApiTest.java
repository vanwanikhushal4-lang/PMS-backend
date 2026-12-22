package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import org.h2.jdbcx.JdbcDataSource;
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

import com.velox.itsm.model.AD_USER_MANAGE;
import com.velox.itsm.model.Deleted_Employees;
import com.velox.itsm.model.loginmaster;

/**
 * Verifies reportingManagerId / reportingToManager support on mobile user create and update APIs.
 */
class MobileReportingManagerApiTest {

	private static final String TEST_SECRET = "ZVXmpqcVL998EIBFXxGYtkpSJDFGFFjco12zP3/JotU=";

	private SessionFactory sessions;
	private TransactionTemplate transactions;
	private JdbcTemplate jdbc;
	private JwtService jwtService;
	private MockMvc mockMvc;

	@BeforeEach
	void setup() {
		JdbcDataSource h2 = new JdbcDataSource();
		h2.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
		DataSource dataSource = h2;

		LocalSessionFactoryBuilder builder = new LocalSessionFactoryBuilder(dataSource);
		builder.setProperty("hibernate.dialect", "org.hibernate.dialect.H2Dialect");
		builder.setProperty("hibernate.hbm2ddl.auto", "create-drop");
		builder.addAnnotatedClasses(loginmaster.class, AD_USER_MANAGE.class, Deleted_Employees.class);
		sessions = builder.buildSessionFactory();
		HibernateTransactionManager txManager = new HibernateTransactionManager(sessions);
		txManager.afterPropertiesSet();
		transactions = new TransactionTemplate(txManager);
		jdbc = new JdbcTemplate(dataSource);

		jwtService = new JwtService(TEST_SECRET, 60_000L);
		MobileUserService userService = new MobileUserService(sessions);
		MobileAdminUserService adminUserService = new MobileAdminUserService(
				sessions, org.mockito.Mockito.mock(com.velox.itsm.service.AllMasters.class));
		mockMvc = MockMvcBuilders.standaloneSetup(
				new MobileUserController(userService),
				new MobileAdminUserController(adminUserService))
				.setControllerAdvice(new MobileApiExceptionHandler())
				.addInterceptors(new JwtAuthInterceptor(jwtService))
				.build();

		jdbc.update("INSERT INTO LOGINMASTER (LOGINID, COMPANY, USERNAME, FULL_NAME, ACTIVE_STATUS, ROLE_TYPE) VALUES"
				+ " (1,'Alpha','admin1','Nina Admin','True','Admin'),"
				+ " (2,'Alpha','pm1','Aarohi PM','True','Project Manager'),"
				+ " (3,'Alpha','lead1','Sana Lead','True','Team Lead'),"
				+ " (4,'Alpha','inactive1','Old Mgr','False','Manager'),"
				+ " (5,'Beta','beta_mgr','Beta Mgr','True','Manager')");
		jdbc.update("UPDATE LOGINMASTER SET REPORTING_TO_MANAGER = '2' WHERE LOGINID = 3");
	}

	@AfterEach
	void tearDown() {
		if (sessions != null) {
			sessions.close();
		}
	}

	@Test
	void createAndUpdateUsersSupportReportingManagerAndRejectInvalidTargets() {
		String adminToken = tokenFor("admin1", "Admin", "Alpha");
		transactions.execute(status -> {
			try {
				// 1) POST /api/mobile/users with numeric reportingManagerId
				mockMvc.perform(post("/api/mobile/users")
						.header("Authorization", adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"dev_a\",\"password\":\"Velox@123\",\"firstName\":\"Dev\",\"lastName\":\"A\","
								+ "\"email\":\"deva@velox.local\",\"role\":\"Developer\",\"company\":\"Alpha\",\"reportingManagerId\":\"3\"}"))
						.andExpect(status().isCreated())
						.andExpect(jsonPath("$.reportingToManager").value("3"));
				sessions.getCurrentSession().flush();
				assertEquals("3", jdbc.queryForObject(
						"SELECT REPORTING_TO_MANAGER FROM LOGINMASTER WHERE USERNAME = 'dev_a'", String.class));

				// 2) POST /api/mobile/admin/users with username reportingToManager (normalized to LOGINID)
				mockMvc.perform(post("/api/mobile/admin/users")
						.header("Authorization", adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"dev_b\",\"roleType\":\"Developer\",\"password\":\"Velox@123\","
								+ "\"confirmPassword\":\"Velox@123\",\"firstName\":\"Dev\",\"lastName\":\"B\","
								+ "\"email\":\"devb@velox.local\",\"company\":\"Alpha\",\"reportingToManager\":\"pm1\"}"))
						.andExpect(status().isCreated())
						.andExpect(jsonPath("$.data.reportingToManager").value("2"));
				sessions.getCurrentSession().flush();
				Integer devBId = jdbc.queryForObject(
						"SELECT LOGINID FROM LOGINMASTER WHERE USERNAME = 'dev_b'", Integer.class);

				// 3) PUT omitting reportingManagerId keeps existing value
				mockMvc.perform(put("/api/mobile/admin/users/" + devBId)
						.header("Authorization", adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"designation\":\"Senior Developer\"}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data.reportingToManager").value("2"));

				// 4) PUT updating reportingManagerId changes it cleanly
				mockMvc.perform(put("/api/mobile/admin/users/" + devBId)
						.header("Authorization", adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reportingManagerId\":\"3\"}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data.reportingToManager").value("3"));

				// 5) Reject self, cycle, inactive, and cross-company managers
				mockMvc.perform(put("/api/mobile/admin/users/" + devBId)
						.header("Authorization", adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reportingManagerId\":\"" + devBId + "\"}"))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_reporting_manager"));

				// 3 already reports to 2, so making 2 report to 3 creates a cycle
				mockMvc.perform(put("/api/mobile/admin/users/2")
						.header("Authorization", adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reportingManagerId\":\"3\"}"))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_reporting_manager"));

				mockMvc.perform(put("/api/mobile/admin/users/" + devBId)
						.header("Authorization", adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reportingManagerId\":\"4\"}"))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_reporting_manager"));

				mockMvc.perform(put("/api/mobile/admin/users/" + devBId)
						.header("Authorization", adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reportingManagerId\":\"5\"}"))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.error").value("invalid_reporting_manager"));

				// 6) PUT with empty string clears REPORTING_TO_MANAGER
				mockMvc.perform(put("/api/mobile/admin/users/" + devBId)
						.header("Authorization", adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reportingManagerId\":\"\"}"))
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data.reportingToManager").doesNotExist());
				sessions.getCurrentSession().flush();
				assertNull(jdbc.queryForObject(
						"SELECT REPORTING_TO_MANAGER FROM LOGINMASTER WHERE LOGINID = " + devBId, String.class));
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
			return null;
		});
	}

	private String tokenFor(String username, String role, String company) {
		MobileUserClaims claims = new MobileUserClaims(
				username, username, role, company, company.toLowerCase(), role, "HQ", "Eng", "Eng", List.of("Home", "PMS"));
		return "Bearer " + jwtService.generateToken(claims);
	}
}
