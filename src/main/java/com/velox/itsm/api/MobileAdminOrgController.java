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
import org.springframework.web.multipart.MultipartFile;

/**
 * JWT-protected Admin endpoints for organization structure, designations, responsibilities, clients, and TL mappings.
 */
@RestController
@RequestMapping("/api/mobile/admin/org")
public class MobileAdminOrgController {

	private final MobileAdminOrgService orgService;

	public MobileAdminOrgController(MobileAdminOrgService orgService) {
		this.orgService = orgService;
	}

	// ---- Companies ----

	@GetMapping("/companies")
	public ResponseEntity<Map<String, Object>> listCompanies(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(orgService.listCompanies());
	}

	@PostMapping("/companies")
	public ResponseEntity<Map<String, Object>> createCompany(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Company created", orgService.createCompany(body));
	}

	@PutMapping("/companies/{id}")
	public ResponseEntity<Map<String, Object>> updateCompany(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Company updated", orgService.updateCompany(id, body));
	}

	@DeleteMapping("/companies/{id}")
	public ResponseEntity<Map<String, Object>> deleteCompany(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Company deleted", orgService.deleteCompany(id));
	}

	// ---- Company Codes ----

	@GetMapping("/company-codes")
	public ResponseEntity<Map<String, Object>> listCompanyCodes(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(orgService.listCompanyCodes());
	}

	@PostMapping("/company-codes")
	public ResponseEntity<Map<String, Object>> createCompanyCode(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Company code created", orgService.createCompanyCode(body));
	}

	@PutMapping("/company-codes/{id}")
	public ResponseEntity<Map<String, Object>> updateCompanyCode(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Company code updated", orgService.updateCompanyCode(id, body));
	}

	@DeleteMapping("/company-codes/{id}")
	public ResponseEntity<Map<String, Object>> deleteCompanyCode(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Company code deleted", orgService.deleteCompanyCode(id));
	}

	// ---- Sites / Branches ----

	@GetMapping("/sites")
	public ResponseEntity<Map<String, Object>> listSites(
			@RequestParam(value = "company", required = false) String company,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(orgService.listSites(company));
	}

	@PostMapping("/sites")
	public ResponseEntity<Map<String, Object>> createSite(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Site created", orgService.createSite(body));
	}

	@PutMapping("/sites/{id}")
	public ResponseEntity<Map<String, Object>> updateSite(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Site updated", orgService.updateSite(id, body));
	}

	@DeleteMapping("/sites/{id}")
	public ResponseEntity<Map<String, Object>> deleteSite(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Site deleted", orgService.deleteSite(id));
	}

	// ---- Departments ----

	@GetMapping("/departments")
	public ResponseEntity<Map<String, Object>> listDepartments(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(orgService.listDepartments());
	}

	@PostMapping("/departments")
	public ResponseEntity<Map<String, Object>> createDepartment(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Department created", orgService.createDepartment(body));
	}

	@PutMapping("/departments/{id}")
	public ResponseEntity<Map<String, Object>> updateDepartment(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Department updated", orgService.updateDepartment(id, body));
	}

	@DeleteMapping("/departments/{id}")
	public ResponseEntity<Map<String, Object>> deleteDepartment(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Department deleted", orgService.deleteDepartment(id));
	}

	// ---- Composites ----

	@GetMapping("/composites")
	public ResponseEntity<Map<String, Object>> listComposites(
			@RequestParam(value = "company", required = false) String company,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(orgService.listComposites(company));
	}

	@PostMapping("/composites")
	public ResponseEntity<Map<String, Object>> createComposite(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Composite mapping created", orgService.createComposite(body));
	}

	@PutMapping("/composites/{id}")
	public ResponseEntity<Map<String, Object>> updateComposite(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Composite mapping updated", orgService.updateComposite(id, body));
	}

	@DeleteMapping("/composites/{id}")
	public ResponseEntity<Map<String, Object>> deleteComposite(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Composite mapping deleted", orgService.deleteComposite(id));
	}

	@PostMapping("/composites/bulk-upload")
	public ResponseEntity<Map<String, Object>> bulkUploadComposites(
			@RequestParam("file") MultipartFile file, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Composite bulk upload processed", orgService.bulkUploadComposites(file));
	}

	// ---- Designations ----

	@GetMapping("/designations")
	public ResponseEntity<Map<String, Object>> listDesignations(
			@RequestParam(value = "company", required = false) String company,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(orgService.listDesignations(company));
	}

	@PostMapping("/designations")
	public ResponseEntity<Map<String, Object>> createDesignation(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Designation created", orgService.createDesignation(body));
	}

	@PutMapping("/designations/{id}")
	public ResponseEntity<Map<String, Object>> updateDesignation(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Designation updated", orgService.updateDesignation(id, body));
	}

	@DeleteMapping("/designations/{id}")
	public ResponseEntity<Map<String, Object>> deleteDesignation(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Designation deleted", orgService.deleteDesignation(id));
	}

	// ---- Responsibilities ----

	@GetMapping("/responsibilities")
	public ResponseEntity<Map<String, Object>> listResponsibilities(
			@RequestParam(value = "company", required = false) String company,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(orgService.listResponsibilities(company));
	}

	@PostMapping("/responsibilities")
	public ResponseEntity<Map<String, Object>> createResponsibility(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Responsibility created", orgService.createResponsibility(body));
	}

	@PutMapping("/responsibilities/{id}")
	public ResponseEntity<Map<String, Object>> updateResponsibility(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Responsibility updated", orgService.updateResponsibility(id, body));
	}

	@DeleteMapping("/responsibilities/{id}")
	public ResponseEntity<Map<String, Object>> deleteResponsibility(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Responsibility deleted", orgService.deleteResponsibility(id));
	}

	// ---- Clients (PMS & Support) ----

	@GetMapping("/clients")
	public ResponseEntity<Map<String, Object>> listClients(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(orgService.listClients(false));
	}

	@PostMapping("/clients")
	public ResponseEntity<Map<String, Object>> createClient(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Client created", orgService.createClient(false, body));
	}

	@PutMapping("/clients/{id}")
	public ResponseEntity<Map<String, Object>> updateClient(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Client updated", orgService.updateClient(false, id, body));
	}

	@DeleteMapping("/clients/{id}")
	public ResponseEntity<Map<String, Object>> deleteClient(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Client deleted", orgService.deleteClient(false, id));
	}

	@GetMapping("/clients-support")
	public ResponseEntity<Map<String, Object>> listSupportClients(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(orgService.listClients(true));
	}

	@PostMapping("/clients-support")
	public ResponseEntity<Map<String, Object>> createSupportClient(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Support client created", orgService.createClient(true, body));
	}

	@PutMapping("/clients-support/{id}")
	public ResponseEntity<Map<String, Object>> updateSupportClient(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Support client updated", orgService.updateClient(true, id, body));
	}

	@DeleteMapping("/clients-support/{id}")
	public ResponseEntity<Map<String, Object>> deleteSupportClient(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Support client deleted", orgService.deleteClient(true, id));
	}

	// ---- Team Leaders (PMS & Support) ----

	@GetMapping("/team-leaders")
	public ResponseEntity<Map<String, Object>> listTeamLeaders(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(orgService.listTeamLeaders(false));
	}

	@PostMapping("/team-leaders")
	public ResponseEntity<Map<String, Object>> createTeamLeader(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Team leader mapping created", orgService.createTeamLeader(false, body));
	}

	@PutMapping("/team-leaders/{id}")
	public ResponseEntity<Map<String, Object>> updateTeamLeader(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Team leader mapping updated", orgService.updateTeamLeader(false, id, body));
	}

	@DeleteMapping("/team-leaders/{id}")
	public ResponseEntity<Map<String, Object>> deleteTeamLeader(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Team leader mapping deleted", orgService.deleteTeamLeader(false, id));
	}

	@GetMapping("/team-leaders-support")
	public ResponseEntity<Map<String, Object>> listSupportTeamLeaders(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(orgService.listTeamLeaders(true));
	}

	@PostMapping("/team-leaders-support")
	public ResponseEntity<Map<String, Object>> createSupportTeamLeader(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Support team leader mapping created", orgService.createTeamLeader(true, body));
	}

	@PutMapping("/team-leaders-support/{id}")
	public ResponseEntity<Map<String, Object>> updateSupportTeamLeader(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Support team leader mapping updated", orgService.updateTeamLeader(true, id, body));
	}

	@DeleteMapping("/team-leaders-support/{id}")
	public ResponseEntity<Map<String, Object>> deleteSupportTeamLeader(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Support team leader mapping deleted", orgService.deleteTeamLeader(true, id));
	}
}
