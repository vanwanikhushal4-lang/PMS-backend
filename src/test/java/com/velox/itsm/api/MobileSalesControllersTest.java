package com.velox.itsm.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
 * Verifies routing, role guards, and normalized JSON contracts for Phase 4 Sales & Finance mobile endpoints.
 */
class MobileSalesControllersTest {

	private static final String TEST_SECRET = "ZVXmpqcVL998EIBFXxGYtkpSJDFGFFjco12zP3/JotU=";

	private JwtService jwtService;
	private MobileSalesProposalService proposalService;
	private MobilePurchaseOrderService poService;
	private MobileCommercialService commercialService;
	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		jwtService = new JwtService(TEST_SECRET, 60_000L);
		proposalService = mock(MobileSalesProposalService.class);
		poService = mock(MobilePurchaseOrderService.class);
		commercialService = mock(MobileCommercialService.class);

		mockMvc = MockMvcBuilders.standaloneSetup(
				new MobileSalesProposalController(proposalService),
				new MobilePurchaseOrderController(poService),
				new MobileCommercialController(commercialService))
				.setControllerAdvice(new MobileApiExceptionHandler())
				.addInterceptors(new JwtAuthInterceptor(jwtService))
				.build();
	}

	private String tokenFor(String username, String role) {
		return "Bearer " + jwtService.generateToken(new MobileUserClaims(
				username, username + " Name", role, "Velox", "vspl",
				role, "Vashi", "Sales", "Commercial", Arrays.asList("Home")));
	}

	@Test
	void proposalCreateRevisionAndMdApproval() throws Exception {
		Map<String, Object> created = new LinkedHashMap<>();
		created.put("id", 15);
		created.put("vlxId", "VP-15");
		created.put("status", "Sent For SALES Approval");
		when(proposalService.createProposal(any(), any())).thenReturn(created);

		mockMvc.perform(post("/api/mobile/sales/proposals")
				.header("Authorization", tokenFor("si1", "Sales_Initiator"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"clientName\":\"ACME Bank\",\"grandTotal\":\"250000\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.vlxId").value("VP-15"));

		Map<String, Object> mdApproved = new LinkedHashMap<>();
		mdApproved.put("id", 15);
		mdApproved.put("status", "Approved By MD");
		when(proposalService.mdReviewProposal(eq(15), any(), any())).thenReturn(mdApproved);

		mockMvc.perform(post("/api/mobile/sales/proposals/15/md-review")
				.header("Authorization", tokenFor("md1", "MD"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"approve\",\"note\":\"Proceed with PO\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("Approved By MD"));
	}

	@Test
	void purchaseOrderCollectionReviewAndRoleGuard() throws Exception {
		when(poService.collectionReviewPurchaseOrder(eq(8), any(), any()))
				.thenThrow(new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", "Collection role required"));

		mockMvc.perform(post("/api/mobile/sales/purchase-orders/8/collection-review")
				.header("Authorization", tokenFor("u1", "User"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"approve\"}"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error").value("forbidden"));

		Map<String, Object> formA = new LinkedHashMap<>();
		formA.put("id", 3);
		formA.put("poNumber", "PO-888");
		when(poService.createFormA(any(), any())).thenReturn(formA);

		mockMvc.perform(post("/api/mobile/sales/forms/form-a")
				.header("Authorization", tokenFor("si1", "Sales_Initiator"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"poNumber\":\"PO-888\",\"customerPartyName\":\"ACME Bank\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.poNumber").value("PO-888"));
	}

	@Test
	void licenseApprovalAndRegistrationListing() throws Exception {
		Map<String, Object> lic = new LinkedHashMap<>();
		lic.put("id", 4);
		lic.put("vlStatus", "Approved By BH");
		when(commercialService.bhReviewLicense(eq(4), any(), any())).thenReturn(lic);

		mockMvc.perform(post("/api/mobile/sales/licenses/4/bh-review")
				.header("Authorization", tokenFor("bh1", "Business_Head"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"decision\":\"approve\",\"note\":\"Cleared\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.data.vlStatus").value("Approved By BH"));

		when(commercialService.listRegistrations(any(), any(), any())).thenReturn(Collections.emptyList());
		mockMvc.perform(get("/api/mobile/sales/registrations")
				.header("Authorization", tokenFor("cm1", "Collection_Manager")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("success"))
				.andExpect(jsonPath("$.count").value(0));
	}
}
