package com.velox.itsm.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Verifies routing, role authorization, and normalized JSON contracts for Phase 5 E-Form mobile endpoints.
 */
class MobileEFormControllersTest {

	private static final String TEST_SECRET = "ZVXmpqcVL998EIBFXxGYtkpSJDFGFFjco12zP3/JotU=";

	private JwtService jwtService;
	private MobileEFormAccessService accessService;
	private MobileEFormSoftwareService softwareService;
	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		jwtService = new JwtService(TEST_SECRET, 60_000L);
		accessService = mock(MobileEFormAccessService.class);
		softwareService = mock(MobileEFormSoftwareService.class);

		mockMvc = MockMvcBuilders.standaloneSetup(
				new MobileEFormAccessController(accessService),
				new MobileEFormSoftwareController(softwareService))
				.setControllerAdvice(new MobileApiExceptionHandler())
				.addInterceptors(new JwtAuthInterceptor(jwtService))
				.build();
	}

	private String tokenFor(String username, String role) {
		return "Bearer " + jwtService.generateToken(new MobileUserClaims(
				username, username + " Name", role, "Velox", "vspl",
				role, "Vashi", "IT", "EForms", Arrays.asList("Home")));
	}

	@Test
	void businessIdAndSmtpRequestsWorkWithRoleGuards() throws Exception {
		Map<String, Object> biz = new LinkedHashMap<>();
		biz.put("id", 3);
		biz.put("ticketId", "BIZ-3");
		biz.put("status", "Pending For Managers Approval");
		when(accessService.createBusinessIdRequest(any(), any())).thenReturn(biz);

		mockMvc.perform(post("/api/mobile/eforms/business-ids")
				.header("Authorization", tokenFor("emp1", "Employee"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"businessTypeId\":\"Functional\",\"businessIdName\":\"soc-alerts\",\"description\":\"New SOC mailbox\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.ticketId").value("BIZ-3"));

		when(accessService.deleteAdUser(eq(9), any()))
				.thenThrow(new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", "Admin or Support required"));
		mockMvc.perform(delete("/api/mobile/eforms/ad-users/9")
				.header("Authorization", tokenFor("emp1", "Employee")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error").value("forbidden"));
	}

	@Test
	void smtpApprovalFlowAndDashboard() throws Exception {
		Map<String, Object> dash = new LinkedHashMap<>();
		dash.put("smtpRequests", 4L);
		when(accessService.getDashboard(any())).thenReturn(dash);

		mockMvc.perform(get("/api/mobile/eforms/dashboard")
				.header("Authorization", tokenFor("admin1", "Admin")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.smtpRequests").value(4));

		Map<String, Object> mailDone = new LinkedHashMap<>();
		mailDone.put("id", 7);
		mailDone.put("status", "Resolved");
		when(accessService.mailAdminReviewSmtp(eq(7), any(), any())).thenReturn(mailDone);

		mockMvc.perform(post("/api/mobile/eforms/smtp/7/mail-admin-review")
				.header("Authorization", tokenFor("mail1", "Mail_Admin"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"resolve\",\"note\":\"Relay enabled\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("Resolved"));
	}

	@Test
	void softwareRequestReleaseTransferAndInventoryWork() throws Exception {
		when(softwareService.listMySoftware(any(), any())).thenReturn(Collections.emptyList());
		mockMvc.perform(get("/api/mobile/eforms/my-software")
				.header("Authorization", tokenFor("emp1", "Employee")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.count").value(0));

		Map<String, Object> resolved = new LinkedHashMap<>();
		resolved.put("id", 11);
		resolved.put("status", "Resolved");
		when(softwareService.supportResolveSoftwareRequest(eq(11), any(), any())).thenReturn(resolved);

		mockMvc.perform(post("/api/mobile/eforms/software-requests/11/support-resolve")
				.header("Authorization", tokenFor("sup1", "Remote_Support"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"resolve\",\"note\":\"Installed v2.4\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("Resolved"));

		Map<String, Object> tr = new LinkedHashMap<>();
		tr.put("id", 5);
		tr.put("status", "Pending For Recipient Manager Approval");
		when(softwareService.reviewSoftwareTransfer(eq(5), any(), any())).thenReturn(tr);

		mockMvc.perform(post("/api/mobile/eforms/software-transfers/5/review")
				.header("Authorization", tokenFor("mgr1", "Support_Manager"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"stage\":\"manager\",\"decision\":\"approve\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("Pending For Recipient Manager Approval"));
	}
}
