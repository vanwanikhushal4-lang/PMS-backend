package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.createdData;
import static com.velox.itsm.api.MobileApiResponses.okItems;
import static com.velox.itsm.api.MobileApiResponses.okMessage;

import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * JWT-protected Admin endpoints for Mail, SMS, Email Auth, Integrations, Templates, and Outage notifications.
 */
@RestController
@RequestMapping("/api/mobile/admin/config")
public class MobileAdminConfigController {

	private final MobileAdminConfigService configService;

	public MobileAdminConfigController(MobileAdminConfigService configService) {
		this.configService = configService;
	}

	// ---- Mail Servers ----

	@GetMapping("/mail-servers")
	public ResponseEntity<Map<String, Object>> listMailServers(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(configService.listMailServers(company));
	}

	@PostMapping("/mail-servers")
	public ResponseEntity<Map<String, Object>> createMailServer(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Mail server created", configService.createMailServer(body));
	}

	@PutMapping("/mail-servers/{id}")
	public ResponseEntity<Map<String, Object>> updateMailServer(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Mail server updated", configService.updateMailServer(id, body));
	}

	@DeleteMapping("/mail-servers/{id}")
	public ResponseEntity<Map<String, Object>> deleteMailServer(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Mail server deleted", configService.deleteMailServer(id));
	}

	// ---- SMS Config ----

	@GetMapping("/sms")
	public ResponseEntity<Map<String, Object>> listSmsConfigs(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(configService.listSmsConfigs(company));
	}

	@PostMapping("/sms")
	public ResponseEntity<Map<String, Object>> saveSmsConfig(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("SMS config saved", configService.saveSmsConfig(body));
	}

	@DeleteMapping("/sms/{id}")
	public ResponseEntity<Map<String, Object>> deleteSmsConfig(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("SMS config deleted", configService.deleteSmsConfig(id));
	}

	// ---- Email Auth ----

	@GetMapping("/email-auth")
	public ResponseEntity<Map<String, Object>> listEmailAuth(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(configService.listEmailAuth());
	}

	@PostMapping("/email-auth")
	public ResponseEntity<Map<String, Object>> createEmailAuth(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Email auth entry created", configService.createEmailAuth(body));
	}

	@PutMapping("/email-auth/{id}")
	public ResponseEntity<Map<String, Object>> updateEmailAuth(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Email auth entry updated", configService.updateEmailAuth(id, body));
	}

	@DeleteMapping("/email-auth/{id}")
	public ResponseEntity<Map<String, Object>> deleteEmailAuth(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Email auth entry deleted", configService.deleteEmailAuth(id));
	}

	// ---- AD Integration ----

	@GetMapping("/ad-integrations")
	public ResponseEntity<Map<String, Object>> listAdIntegrations(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(configService.listAdIntegrations(company));
	}

	@PostMapping("/ad-integrations")
	public ResponseEntity<Map<String, Object>> createAdIntegration(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("AD integration created", configService.createAdIntegration(body));
	}

	@PutMapping("/ad-integrations/{id}")
	public ResponseEntity<Map<String, Object>> updateAdIntegration(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("AD integration updated", configService.updateAdIntegration(id, body));
	}

	@PostMapping("/ad-integrations/test")
	public ResponseEntity<Map<String, Object>> testAdIntegration(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("AD connection tested", configService.testAdIntegration(body));
	}

	@DeleteMapping("/ad-integrations/{id}")
	public ResponseEntity<Map<String, Object>> deleteAdIntegration(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("AD integration deleted", configService.deleteAdIntegration(id));
	}

	// ---- Email Listener Integration ----

	@GetMapping("/email-integrations")
	public ResponseEntity<Map<String, Object>> listEmailListeners(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(configService.listEmailListeners(company));
	}

	@PostMapping("/email-integrations")
	public ResponseEntity<Map<String, Object>> createEmailListener(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Email integration created", configService.createEmailListener(body));
	}

	@PutMapping("/email-integrations/{id}")
	public ResponseEntity<Map<String, Object>> updateEmailListener(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Email integration updated", configService.updateEmailListener(id, body));
	}

	@DeleteMapping("/email-integrations/{id}")
	public ResponseEntity<Map<String, Object>> deleteEmailListener(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Email integration deleted", configService.deleteEmailListener(id));
	}

	// ---- vROPS Integration ----

	@GetMapping("/vrops-integrations")
	public ResponseEntity<Map<String, Object>> listVropsIntegrations(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(configService.listVropsIntegrations());
	}

	@PostMapping("/vrops-integrations")
	public ResponseEntity<Map<String, Object>> createVropsIntegration(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("vROPS integration created", configService.createVropsIntegration(body));
	}

	@DeleteMapping("/vrops-integrations/{id}")
	public ResponseEntity<Map<String, Object>> deleteVropsIntegration(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("vROPS integration deleted", configService.deleteVropsIntegration(id));
	}

	// ---- Mail Templates ----

	@GetMapping("/mail-templates")
	public ResponseEntity<Map<String, Object>> listMailTemplates(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(configService.listMailTemplates(false, company));
	}

	@PostMapping("/mail-templates")
	public ResponseEntity<Map<String, Object>> createMailTemplate(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Mail template created", configService.createMailTemplate(false, body));
	}

	@PutMapping("/mail-templates/{id}")
	public ResponseEntity<Map<String, Object>> updateMailTemplate(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Mail template updated", configService.updateMailTemplate(false, id, body));
	}

	@DeleteMapping("/mail-templates/{id}")
	public ResponseEntity<Map<String, Object>> deleteMailTemplate(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Mail template deleted", configService.deleteMailTemplate(false, id));
	}

	@GetMapping("/eform-mail-templates")
	public ResponseEntity<Map<String, Object>> listEformMailTemplates(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(configService.listMailTemplates(true, company));
	}

	@PostMapping("/eform-mail-templates")
	public ResponseEntity<Map<String, Object>> createEformMailTemplate(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("E-Form mail template created", configService.createMailTemplate(true, body));
	}

	@PutMapping("/eform-mail-templates/{id}")
	public ResponseEntity<Map<String, Object>> updateEformMailTemplate(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("E-Form mail template updated", configService.updateMailTemplate(true, id, body));
	}

	@DeleteMapping("/eform-mail-templates/{id}")
	public ResponseEntity<Map<String, Object>> deleteEformMailTemplate(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("E-Form mail template deleted", configService.deleteMailTemplate(true, id));
	}

	// ---- General, Priority, Category Templates ----

	@GetMapping("/templates")
	public ResponseEntity<Map<String, Object>> listTemplates(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(configService.listTemplates(false));
	}

	@PostMapping("/templates")
	public ResponseEntity<Map<String, Object>> createTemplate(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Template created", configService.createTemplate(false, body));
	}

	@DeleteMapping("/templates/{id}")
	public ResponseEntity<Map<String, Object>> deleteTemplate(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Template deleted", configService.deleteTemplate(false, id));
	}

	@GetMapping("/priority-templates")
	public ResponseEntity<Map<String, Object>> listPriorityTemplates(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(configService.listTemplates(true));
	}

	@PostMapping("/priority-templates")
	public ResponseEntity<Map<String, Object>> createPriorityTemplate(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Priority template created", configService.createTemplate(true, body));
	}

	@DeleteMapping("/priority-templates/{id}")
	public ResponseEntity<Map<String, Object>> deletePriorityTemplate(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Priority template deleted", configService.deleteTemplate(true, id));
	}

	@GetMapping("/category-templates")
	public ResponseEntity<Map<String, Object>> listCategoryTemplates(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(configService.listCategoryTemplates());
	}

	@PostMapping("/category-templates")
	public ResponseEntity<Map<String, Object>> createCategoryTemplate(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Category template created", configService.createCategoryTemplate(body));
	}

	@DeleteMapping("/category-templates/{id}")
	public ResponseEntity<Map<String, Object>> deleteCategoryTemplate(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Category template deleted", configService.deleteCategoryTemplate(id));
	}

	// ---- Outages ----

	@GetMapping("/outages")
	public ResponseEntity<Map<String, Object>> listOutages(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(configService.listOutages(company));
	}

	@PostMapping("/outages")
	public ResponseEntity<Map<String, Object>> createOutage(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileUserClaims user = MobileRoleGuard.requireAdmin(request);
		return createdData("Outage notice created", configService.createOutage(body, user));
	}

	@DeleteMapping("/outages/{id}")
	public ResponseEntity<Map<String, Object>> deleteOutage(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Outage notice deleted", configService.deleteOutage(id));
	}
}
