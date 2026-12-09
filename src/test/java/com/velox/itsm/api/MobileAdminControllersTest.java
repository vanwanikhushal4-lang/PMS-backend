package com.velox.itsm.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Verifies JWT auth, Admin/HR/User role guards, and normalized JSON payloads across the new mobile Admin and Master endpoints.
 */
class MobileAdminControllersTest {

	private static final String TEST_SECRET = "ZVXmpqcVL998EIBFXxGYtkpSJDFGFFjco12zP3/JotU=";

	private JwtService jwtService;
	private MobileAdminUserService userService;
	private MobileAdminOrgService orgService;
	private MobileAdminCatalogService catalogService;
	private MobileAdminHelpdeskService helpdeskService;
	private MobileAdminConfigService configService;
	private MobileMasterService masterService;
	private MobileDashboardService dashboardService;
	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		jwtService = new JwtService(TEST_SECRET, 60_000L);
		userService = mock(MobileAdminUserService.class);
		orgService = mock(MobileAdminOrgService.class);
		catalogService = mock(MobileAdminCatalogService.class);
		helpdeskService = mock(MobileAdminHelpdeskService.class);
		configService = mock(MobileAdminConfigService.class);
		masterService = mock(MobileMasterService.class);
		dashboardService = mock(MobileDashboardService.class);

		mockMvc = MockMvcBuilders.standaloneSetup(
				new MobileAdminUserController(userService),
				new MobileAdminOrgController(orgService),
				new MobileAdminCatalogController(catalogService),
				new MobileAdminHelpdeskController(helpdeskService),
				new MobileAdminConfigController(configService),
				new MobileMasterController(masterService),
				new MobileDashboardController(dashboardService))
				.setControllerAdvice(new MobileApiExceptionHandler())
				.addInterceptors(new JwtAuthInterceptor(jwtService))
				.build();
	}

	private String tokenFor(String username, String role) {
		return "Bearer " + jwtService.generateToken(new MobileUserClaims(
				username, username + " Name", role, "Velox", "vspl",
				role, "Vashi", "IT", "", Arrays.asList("Home", "LoginMaster")));
	}

	@Test
	void unauthenticatedRequestReturns401() throws Exception {
		mockMvc.perform(get("/api/mobile/admin/users"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.error").value("unauthorized"));
	}

	@Test
	void nonAdminRolesAreForbiddenOnAdminEndpoints() throws Exception {
		for (String role : Arrays.asList("User", "Developer", "Sales_Initiator", "HR")) {
			String auth = tokenFor("emp1", role);
			mockMvc.perform(get("/api/mobile/admin/users").header("Authorization", auth))
					.andExpect(status().isForbidden())
					.andExpect(jsonPath("$.error").value("forbidden"));
			mockMvc.perform(post("/api/mobile/admin/org/companies")
					.header("Authorization", auth)
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"companyName\":\"Acme\"}"))
					.andExpect(status().isForbidden())
					.andExpect(jsonPath("$.error").value("forbidden"));
			mockMvc.perform(get("/api/mobile/admin/catalog/products").header("Authorization", auth))
					.andExpect(status().isForbidden());
			mockMvc.perform(get("/api/mobile/admin/helpdesk/sla/incidents").header("Authorization", auth))
					.andExpect(status().isForbidden());
			mockMvc.perform(get("/api/mobile/admin/config/mail-servers").header("Authorization", auth))
					.andExpect(status().isForbidden());
			mockMvc.perform(get("/api/mobile/dashboard/admin").header("Authorization", auth))
					.andExpect(status().isForbidden());
		}
	}

	@Test
	void hrDashboardAllowsAdminAndHrAndBlocksUser() throws Exception {
		Map<String, Object> summary = new LinkedHashMap<>();
		summary.put("activeEmployees", 42L);
		when(dashboardService.getHrDashboardSummary(isNull())).thenReturn(summary);

		mockMvc.perform(get("/api/mobile/dashboard/hr").header("Authorization", tokenFor("hr1", "HR")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.activeEmployees").value(42));

		mockMvc.perform(get("/api/mobile/dashboard/hr").header("Authorization", tokenFor("adm", "Admin")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"));

		mockMvc.perform(get("/api/mobile/dashboard/hr").header("Authorization", tokenFor("u1", "User")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error").value("forbidden"));
	}

	@Test
	void adminCrudEndpointsReturnNormalizedJson() throws Exception {
		String adminAuth = tokenFor("admin1", "Admin");

		Map<String, Object> userItem = new LinkedHashMap<>();
		userItem.put("id", 10);
		userItem.put("username", "jdoe");
		when(userService.listUsers(isNull(), isNull(), isNull())).thenReturn(Collections.singletonList(userItem));
		when(userService.createUser(any(MobileAdminUserRequest.class))).thenReturn(userItem);

		mockMvc.perform(get("/api/mobile/admin/users").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.count").value(1))
				.andExpect(jsonPath("$.items[0].username").value("jdoe"));

		mockMvc.perform(post("/api/mobile/admin/users")
				.header("Authorization", adminAuth)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"username\":\"jdoe\",\"password\":\"secret12\",\"roleType\":\"User\",\"company\":\"Velox\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.username").value("jdoe"));

		Map<String, Object> company = new LinkedHashMap<>();
		company.put("id", 3);
		company.put("companyName", "Velox");
		when(orgService.createCompany(any())).thenReturn(company);
		when(orgService.deleteCompany(3)).thenReturn(Collections.singletonMap("deleted", true));

		mockMvc.perform(post("/api/mobile/admin/org/companies")
				.header("Authorization", adminAuth)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"companyName\":\"Velox\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.companyName").value("Velox"));

		mockMvc.perform(delete("/api/mobile/admin/org/companies/3").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.deleted").value(true));

		Map<String, Object> sla = new LinkedHashMap<>();
		sla.put("id", 7);
		sla.put("priority", "High");
		when(helpdeskService.updateResolutionSla(eq(false), eq(7), any())).thenReturn(sla);

		mockMvc.perform(put("/api/mobile/admin/helpdesk/sla/incidents/7")
				.header("Authorization", adminAuth)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"priority\":\"High\",\"hours\":4}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.priority").value("High"));

		Map<String, Object> mail = new LinkedHashMap<>();
		mail.put("id", 2);
		mail.put("host", "smtp.example.com");
		when(configService.listMailServers(isNull())).thenReturn(Collections.singletonList(mail));

		mockMvc.perform(get("/api/mobile/admin/config/mail-servers").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.items[0].host").value("smtp.example.com"));
	}

	@Test
	void authenticatedUsersCanReadGeneralMasterDropdowns() throws Exception {
		String userAuth = tokenFor("u1", "User");
		Map<String, Object> comp = new LinkedHashMap<>();
		comp.put("companyName", "Velox");
		comp.put("companyCode", "vspl");
		when(masterService.getCompanies()).thenReturn(Collections.singletonList(comp));

		mockMvc.perform(get("/api/mobile/masters/companies").header("Authorization", userAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.items[0].companyCode").value("vspl"));
	}
}
