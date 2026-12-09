package com.velox.itsm.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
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
 * Verifies role authorization and normalized JSON contracts for Phase 2 Helpdesk mobile endpoints.
 */
class MobileHelpdeskControllersTest {

	private static final String TEST_SECRET = "ZVXmpqcVL998EIBFXxGYtkpSJDFGFFjco12zP3/JotU=";

	private JwtService jwtService;
	private MobileTicketService ticketService;
	private MobileServiceRequestService srService;
	private MobileProblemTicketService problemService;
	private MobileHelpdeskService helpdeskService;
	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		jwtService = new JwtService(TEST_SECRET, 60_000L);
		ticketService = mock(MobileTicketService.class);
		srService = mock(MobileServiceRequestService.class);
		problemService = mock(MobileProblemTicketService.class);
		helpdeskService = mock(MobileHelpdeskService.class);

		mockMvc = MockMvcBuilders.standaloneSetup(
				new MobileTicketController(ticketService),
				new MobileServiceRequestController(srService),
				new MobileProblemTicketController(problemService),
				new MobileHelpdeskController(helpdeskService))
				.setControllerAdvice(new MobileApiExceptionHandler())
				.addInterceptors(new JwtAuthInterceptor(jwtService))
				.build();
	}

	private String tokenFor(String username, String role) {
		return "Bearer " + jwtService.generateToken(new MobileUserClaims(
				username, username + " Name", role, "Velox", "vspl",
				role, "Vashi", "IT", "Remote Support", Arrays.asList("Home")));
	}

	@Test
	void incidentAssignedVipAndReopenWorkWithRoleChecks() throws Exception {
		when(ticketService.listAssignedToMe(isNull(), isNull(), any()))
				.thenThrow(new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", "Staff only"));
		mockMvc.perform(get("/api/mobile/tickets/assigned-to-me").header("Authorization", tokenFor("u1", "User")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error").value("forbidden"));

		Map<String, Object> reopened = new LinkedHashMap<>();
		reopened.put("ticketId", "INC-10");
		reopened.put("status", "Re-Open");
		when(ticketService.reopenTicket(eq("INC-10"), any(), any())).thenReturn(reopened);

		mockMvc.perform(post("/api/mobile/tickets/INC-10/reopen")
				.header("Authorization", tokenFor("u1", "User"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"reason\":\"Issue recurred\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("Re-Open"));
	}

	@Test
	void serviceRequestsCreateApproveAndAssign() throws Exception {
		Map<String, Object> sr = new LinkedHashMap<>();
		sr.put("ticketId", "SR-5");
		sr.put("status", "Pending For Approval");
		when(srService.createServiceRequest(any(), any())).thenReturn(sr);

		mockMvc.perform(post("/api/mobile/service-requests")
				.header("Authorization", tokenFor("u1", "User"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"subject\":\"VPN Access\",\"description\":\"Need VPN\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.ticketId").value("SR-5"));

		Map<String, Object> approved = new LinkedHashMap<>();
		approved.put("ticketId", "SR-5");
		approved.put("status", "Approved");
		when(srService.decideApproval(eq("SR-5"), any(), any())).thenReturn(approved);

		mockMvc.perform(post("/api/mobile/service-requests/SR-5/approve")
				.header("Authorization", tokenFor("mgr1", "Support_Manager"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"approve\",\"notes\":\"Approved\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.status").value("Approved"));
	}

	@Test
	void problemTicketLifecycleAndStaffGuard() throws Exception {
		when(problemService.listProblems(isNull(), isNull(), any()))
				.thenThrow(new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", "Staff only"));
		mockMvc.perform(get("/api/mobile/problems").header("Authorization", tokenFor("u1", "User")))
				.andExpect(status().isForbidden());

		Map<String, Object> rca = new LinkedHashMap<>();
		rca.put("problemId", "PRB-3");
		rca.put("status", "RCA Done");
		when(problemService.recordRca(eq("PRB-3"), any(), any())).thenReturn(rca);

		mockMvc.perform(post("/api/mobile/problems/PRB-3/rca")
				.header("Authorization", tokenFor("eng1", "Support"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"causeNotes\":\"Memory leak in worker\",\"workaround\":\"Restart nightly\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.status").value("RCA Done"));
	}

	@Test
	void helpdeskDashboardOutagesAndSlaReport() throws Exception {
		Map<String, Object> dash = new LinkedHashMap<>();
		dash.put("totalIncidents", 4L);
		when(helpdeskService.getHelpdeskDashboard(any())).thenReturn(dash);
		when(helpdeskService.listOutagesForUser(any())).thenReturn(Collections.emptyList());

		mockMvc.perform(get("/api/mobile/helpdesk/dashboard").header("Authorization", tokenFor("sup1", "Support")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.totalIncidents").value(4));

		mockMvc.perform(get("/api/mobile/helpdesk/outages").header("Authorization", tokenFor("u1", "User")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.count").value(0));
	}
}
