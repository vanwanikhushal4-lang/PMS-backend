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
 * JWT-protected Admin endpoints for Product, Pricing, PMS, Software, Terms, and Self-Help catalog masters.
 */
@RestController
@RequestMapping("/api/mobile/admin/catalog")
public class MobileAdminCatalogController {

	private final MobileAdminCatalogService catalogService;

	public MobileAdminCatalogController(MobileAdminCatalogService catalogService) {
		this.catalogService = catalogService;
	}

	// ---- Product Suites ----

	@GetMapping("/product-suites")
	public ResponseEntity<Map<String, Object>> listProductSuites(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(catalogService.listProductSuites());
	}

	@PostMapping("/product-suites")
	public ResponseEntity<Map<String, Object>> createProductSuite(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Product suite created", catalogService.createProductSuite(body));
	}

	@PutMapping("/product-suites/{id}")
	public ResponseEntity<Map<String, Object>> updateProductSuite(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Product suite updated", catalogService.updateProductSuite(id, body));
	}

	@DeleteMapping("/product-suites/{id}")
	public ResponseEntity<Map<String, Object>> deleteProductSuite(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Product suite deleted", catalogService.deleteProductSuite(id));
	}

	// ---- Security Tools ----

	@GetMapping("/security-tools")
	public ResponseEntity<Map<String, Object>> listSecurityTools(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(catalogService.listSecurityTools());
	}

	@PostMapping("/security-tools")
	public ResponseEntity<Map<String, Object>> createSecurityTool(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Security tool created", catalogService.createSecurityTool(body));
	}

	@PutMapping("/security-tools/{id}")
	public ResponseEntity<Map<String, Object>> updateSecurityTool(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Security tool updated", catalogService.updateSecurityTool(id, body));
	}

	@DeleteMapping("/security-tools/{id}")
	public ResponseEntity<Map<String, Object>> deleteSecurityTool(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Security tool deleted", catalogService.deleteSecurityTool(id));
	}

	// ---- Products ----

	@GetMapping("/products")
	public ResponseEntity<Map<String, Object>> listProducts(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(catalogService.listProducts());
	}

	@PostMapping("/products")
	public ResponseEntity<Map<String, Object>> createProduct(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Product created", catalogService.createProduct(body));
	}

	@PutMapping("/products/{id}")
	public ResponseEntity<Map<String, Object>> updateProduct(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Product updated", catalogService.updateProduct(id, body));
	}

	@DeleteMapping("/products/{id}")
	public ResponseEntity<Map<String, Object>> deleteProduct(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Product deleted", catalogService.deleteProduct(id));
	}

	// ---- Prices ----

	@GetMapping("/prices")
	public ResponseEntity<Map<String, Object>> listPrices(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(catalogService.listPrices());
	}

	@PostMapping("/prices")
	public ResponseEntity<Map<String, Object>> createPrice(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Price entry created", catalogService.createPrice(body));
	}

	@PutMapping("/prices/{id}")
	public ResponseEntity<Map<String, Object>> updatePrice(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Price entry updated", catalogService.updatePrice(id, body));
	}

	@DeleteMapping("/prices/{id}")
	public ResponseEntity<Map<String, Object>> deletePrice(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Price entry deleted", catalogService.deletePrice(id));
	}

	// ---- Units ----

	@GetMapping("/units")
	public ResponseEntity<Map<String, Object>> listUnits(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(catalogService.listUnits());
	}

	@PostMapping("/units")
	public ResponseEntity<Map<String, Object>> createUnit(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Unit created", catalogService.createUnit(body));
	}

	@PutMapping("/units/{id}")
	public ResponseEntity<Map<String, Object>> updateUnit(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Unit updated", catalogService.updateUnit(id, body));
	}

	@DeleteMapping("/units/{id}")
	public ResponseEntity<Map<String, Object>> deleteUnit(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Unit deleted", catalogService.deleteUnit(id));
	}

	// ---- Other Costs ----

	@GetMapping("/other-costs")
	public ResponseEntity<Map<String, Object>> listOtherCosts(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(catalogService.listOtherCosts());
	}

	@PostMapping("/other-costs")
	public ResponseEntity<Map<String, Object>> createOtherCost(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Other cost created", catalogService.createOtherCost(body));
	}

	@PutMapping("/other-costs/{id}")
	public ResponseEntity<Map<String, Object>> updateOtherCost(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Other cost updated", catalogService.updateOtherCost(id, body));
	}

	@DeleteMapping("/other-costs/{id}")
	public ResponseEntity<Map<String, Object>> deleteOtherCost(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Other cost deleted", catalogService.deleteOtherCost(id));
	}

	// ---- Project Names ----

	@GetMapping("/projects-master")
	public ResponseEntity<Map<String, Object>> listProjectNames(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(catalogService.listProjectNames());
	}

	@PostMapping("/projects-master")
	public ResponseEntity<Map<String, Object>> createProjectName(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Project master created", catalogService.createProjectName(body));
	}

	@PutMapping("/projects-master/{id}")
	public ResponseEntity<Map<String, Object>> updateProjectName(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Project master updated", catalogService.updateProjectName(id, body));
	}

	@DeleteMapping("/projects-master/{id}")
	public ResponseEntity<Map<String, Object>> deleteProjectName(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Project master deleted", catalogService.deleteProjectName(id));
	}

	// ---- Modules & Functions ----

	@GetMapping("/modules")
	public ResponseEntity<Map<String, Object>> listModules(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(catalogService.listModules());
	}

	@PostMapping("/modules")
	public ResponseEntity<Map<String, Object>> createModule(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Module created", catalogService.createModule(body));
	}

	@PutMapping("/modules/{id}")
	public ResponseEntity<Map<String, Object>> updateModule(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Module updated", catalogService.updateModule(id, body));
	}

	@DeleteMapping("/modules/{id}")
	public ResponseEntity<Map<String, Object>> deleteModule(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Module deleted", catalogService.deleteModule(id));
	}

	@GetMapping("/functions")
	public ResponseEntity<Map<String, Object>> listFunctions(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(catalogService.listFunctions());
	}

	@PostMapping("/functions")
	public ResponseEntity<Map<String, Object>> createFunction(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Function created", catalogService.createFunction(body));
	}

	@DeleteMapping("/functions/{id}")
	public ResponseEntity<Map<String, Object>> deleteFunction(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Function deleted", catalogService.deleteFunction(id));
	}

	// ---- Terms & Conditions ----

	@GetMapping("/terms-conditions")
	public ResponseEntity<Map<String, Object>> listTermsAndConditions(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(catalogService.listTermsAndConditions());
	}

	@PostMapping("/terms-conditions")
	public ResponseEntity<Map<String, Object>> createTermsAndConditions(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Terms & Conditions created", catalogService.createTermsAndConditions(body));
	}

	@PutMapping("/terms-conditions/{id}")
	public ResponseEntity<Map<String, Object>> updateTermsAndConditions(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Terms & Conditions updated", catalogService.updateTermsAndConditions(id, body));
	}

	@DeleteMapping("/terms-conditions/{id}")
	public ResponseEntity<Map<String, Object>> deleteTermsAndConditions(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Terms & Conditions deleted", catalogService.deleteTermsAndConditions(id));
	}

	// ---- Software ----

	@GetMapping("/software")
	public ResponseEntity<Map<String, Object>> listSoftware(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(catalogService.listSoftware());
	}

	@PostMapping("/software")
	public ResponseEntity<Map<String, Object>> createSoftware(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Software entry created", catalogService.createSoftware(body));
	}

	@PutMapping("/software/{id}")
	public ResponseEntity<Map<String, Object>> updateSoftware(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Software entry updated", catalogService.updateSoftware(id, body));
	}

	@DeleteMapping("/software/{id}")
	public ResponseEntity<Map<String, Object>> deleteSoftware(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Software entry deleted", catalogService.deleteSoftware(id));
	}

	// ---- Self-Help ----

	@GetMapping("/self-help")
	public ResponseEntity<Map<String, Object>> listSelfHelp(
			@RequestParam(value = "company", required = false) String company,
			HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(catalogService.listSelfHelp(company));
	}
}
