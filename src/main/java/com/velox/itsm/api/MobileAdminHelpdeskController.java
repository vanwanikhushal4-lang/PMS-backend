package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.createdData;
import static com.velox.itsm.api.MobileApiResponses.okData;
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
 * JWT-protected Admin endpoints for Helpdesk masters, service catalogue, escalations, auto-rules, and SLA settings.
 */
@RestController
@RequestMapping("/api/mobile/admin/helpdesk")
public class MobileAdminHelpdeskController {

	private final MobileAdminHelpdeskService helpdeskService;

	public MobileAdminHelpdeskController(MobileAdminHelpdeskService helpdeskService) {
		this.helpdeskService = helpdeskService;
	}

	// ---- Categories ----

	@GetMapping("/categories")
	public ResponseEntity<Map<String, Object>> listCategories(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listCategories(company));
	}

	@PostMapping("/categories")
	public ResponseEntity<Map<String, Object>> createCategory(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Category created", helpdeskService.createCategory(body));
	}

	@PutMapping("/categories/{id}")
	public ResponseEntity<Map<String, Object>> updateCategory(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Category updated", helpdeskService.updateCategory(id, body));
	}

	@DeleteMapping("/categories/{id}")
	public ResponseEntity<Map<String, Object>> deleteCategory(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Category deleted", helpdeskService.deleteCategory(id));
	}

	// ---- Problem Categories ----

	@GetMapping("/problem-categories")
	public ResponseEntity<Map<String, Object>> listProblemCategories(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listProblemCategories());
	}

	@PostMapping("/problem-categories")
	public ResponseEntity<Map<String, Object>> createProblemCategory(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Problem category created", helpdeskService.createProblemCategory(body));
	}

	@DeleteMapping("/problem-categories/{id}")
	public ResponseEntity<Map<String, Object>> deleteProblemCategory(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Problem category deleted", helpdeskService.deleteProblemCategory(id));
	}

	// ---- Subjects ----

	@GetMapping("/subjects")
	public ResponseEntity<Map<String, Object>> listSubjects(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listSubjects(company));
	}

	@PostMapping("/subjects")
	public ResponseEntity<Map<String, Object>> createSubject(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Subject created", helpdeskService.createSubject(body));
	}

	@PutMapping("/subjects/{id}")
	public ResponseEntity<Map<String, Object>> updateSubject(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Subject updated", helpdeskService.updateSubject(id, body));
	}

	@DeleteMapping("/subjects/{id}")
	public ResponseEntity<Map<String, Object>> deleteSubject(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Subject deleted", helpdeskService.deleteSubject(id));
	}

	// ---- Groups ----

	@GetMapping("/groups")
	public ResponseEntity<Map<String, Object>> listGroups(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listGroups(company));
	}

	@PostMapping("/groups")
	public ResponseEntity<Map<String, Object>> createGroup(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Group created", helpdeskService.createGroup(body));
	}

	@PutMapping("/groups/{id}")
	public ResponseEntity<Map<String, Object>> updateGroup(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Group updated", helpdeskService.updateGroup(id, body));
	}

	@DeleteMapping("/groups/{id}")
	public ResponseEntity<Map<String, Object>> deleteGroup(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Group deleted", helpdeskService.deleteGroup(id));
	}

	// ---- Priorities, Severities, Request Modes, Ticket Tags ----

	@GetMapping("/priorities")
	public ResponseEntity<Map<String, Object>> listPriorities(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listPriorities(company));
	}

	@PostMapping("/priorities")
	public ResponseEntity<Map<String, Object>> createPriority(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Priority created", helpdeskService.createPriority(body));
	}

	@PutMapping("/priorities/{id}")
	public ResponseEntity<Map<String, Object>> updatePriority(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Priority updated", helpdeskService.updatePriority(id, body));
	}

	@DeleteMapping("/priorities/{id}")
	public ResponseEntity<Map<String, Object>> deletePriority(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Priority deleted", helpdeskService.deletePriority(id));
	}

	@GetMapping("/severities")
	public ResponseEntity<Map<String, Object>> listSeverities(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listSeverities(company));
	}

	@PostMapping("/severities")
	public ResponseEntity<Map<String, Object>> createSeverity(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Severity created", helpdeskService.createSeverity(body));
	}

	@PutMapping("/severities/{id}")
	public ResponseEntity<Map<String, Object>> updateSeverity(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Severity updated", helpdeskService.updateSeverity(id, body));
	}

	@DeleteMapping("/severities/{id}")
	public ResponseEntity<Map<String, Object>> deleteSeverity(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Severity deleted", helpdeskService.deleteSeverity(id));
	}

	@GetMapping("/request-modes")
	public ResponseEntity<Map<String, Object>> listRequestModes(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listRequestModes(company));
	}

	@PostMapping("/request-modes")
	public ResponseEntity<Map<String, Object>> createRequestMode(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Request mode created", helpdeskService.createRequestMode(body));
	}

	@PutMapping("/request-modes/{id}")
	public ResponseEntity<Map<String, Object>> updateRequestMode(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Request mode updated", helpdeskService.updateRequestMode(id, body));
	}

	@DeleteMapping("/request-modes/{id}")
	public ResponseEntity<Map<String, Object>> deleteRequestMode(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Request mode deleted", helpdeskService.deleteRequestMode(id));
	}

	@GetMapping("/ticket-tags")
	public ResponseEntity<Map<String, Object>> listTicketTags(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listTicketTags(company));
	}

	@PostMapping("/ticket-tags")
	public ResponseEntity<Map<String, Object>> createTicketTag(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Ticket tag created", helpdeskService.createTicketTag(body));
	}

	@PutMapping("/ticket-tags/{id}")
	public ResponseEntity<Map<String, Object>> updateTicketTag(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Ticket tag updated", helpdeskService.updateTicketTag(id, body));
	}

	@DeleteMapping("/ticket-tags/{id}")
	public ResponseEntity<Map<String, Object>> deleteTicketTag(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Ticket tag deleted", helpdeskService.deleteTicketTag(id));
	}

	// ---- Service Catalogue & Flows ----

	@GetMapping("/service-catalogue")
	public ResponseEntity<Map<String, Object>> listServiceCatalogue(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listServiceCatalogue(company));
	}

	@PostMapping("/service-catalogue")
	public ResponseEntity<Map<String, Object>> createServiceCatalogue(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Service catalogue entry created", helpdeskService.createServiceCatalogue(body));
	}

	@PutMapping("/service-catalogue/{id}")
	public ResponseEntity<Map<String, Object>> updateServiceCatalogue(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Service catalogue entry updated", helpdeskService.updateServiceCatalogue(id, body));
	}

	@DeleteMapping("/service-catalogue/{id}")
	public ResponseEntity<Map<String, Object>> deleteServiceCatalogue(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Service catalogue entry deleted", helpdeskService.deleteServiceCatalogue(id));
	}

	@GetMapping("/service-request-flows")
	public ResponseEntity<Map<String, Object>> listServiceRequestFlows(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listServiceRequestFlows(company));
	}

	@PostMapping("/service-request-flows")
	public ResponseEntity<Map<String, Object>> createServiceRequestFlow(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Service request flow created", helpdeskService.createServiceRequestFlow(body));
	}

	@PutMapping("/service-request-flows/{id}")
	public ResponseEntity<Map<String, Object>> updateServiceRequestFlow(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Service request flow updated", helpdeskService.updateServiceRequestFlow(id, body));
	}

	@DeleteMapping("/service-request-flows/{id}")
	public ResponseEntity<Map<String, Object>> deleteServiceRequestFlow(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Service request flow deleted", helpdeskService.deleteServiceRequestFlow(id));
	}

	// ---- Ticket Owners, Escalation Matrix, Escalations ----

	@GetMapping("/ticket-owners")
	public ResponseEntity<Map<String, Object>> listTicketOwners(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listTicketOwners(company));
	}

	@PostMapping("/ticket-owners")
	public ResponseEntity<Map<String, Object>> createTicketOwner(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Ticket owner created", helpdeskService.createTicketOwner(body));
	}

	@DeleteMapping("/ticket-owners/{id}")
	public ResponseEntity<Map<String, Object>> deleteTicketOwner(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Ticket owner deleted", helpdeskService.deleteTicketOwner(id));
	}

	@GetMapping("/escalation-matrix")
	public ResponseEntity<Map<String, Object>> listEscalationMatrix(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listEscalationMatrix(company));
	}

	@PostMapping("/escalation-matrix")
	public ResponseEntity<Map<String, Object>> createEscalationMatrix(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Escalation matrix created", helpdeskService.createEscalationMatrix(body));
	}

	@DeleteMapping("/escalation-matrix/{id}")
	public ResponseEntity<Map<String, Object>> deleteEscalationMatrix(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Escalation matrix deleted", helpdeskService.deleteEscalationMatrix(id));
	}

	@GetMapping("/escalations")
	public ResponseEntity<Map<String, Object>> listEscalations(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listEscalations(company));
	}

	@PostMapping("/escalations")
	public ResponseEntity<Map<String, Object>> createEscalation(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Escalation created", helpdeskService.createEscalation(body));
	}

	@DeleteMapping("/escalations/{id}")
	public ResponseEntity<Map<String, Object>> deleteEscalation(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Escalation deleted", helpdeskService.deleteEscalation(id));
	}

	// ---- Auto-Assign & Auto-Close ----

	@GetMapping("/auto-assign")
	public ResponseEntity<Map<String, Object>> listAutoAssign(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listAutoAssign(company));
	}

	@PostMapping("/auto-assign")
	public ResponseEntity<Map<String, Object>> createAutoAssign(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Auto-assign rule created", helpdeskService.createAutoAssign(body));
	}

	@DeleteMapping("/auto-assign/{id}")
	public ResponseEntity<Map<String, Object>> deleteAutoAssign(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Auto-assign rule deleted", helpdeskService.deleteAutoAssign(id));
	}

	@GetMapping("/auto-close/incidents")
	public ResponseEntity<Map<String, Object>> listAutoCloseIncidents(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listAutoClose(false, company));
	}

	@PostMapping("/auto-close/incidents")
	public ResponseEntity<Map<String, Object>> createAutoCloseIncident(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Incident auto-close rule created", helpdeskService.createAutoClose(false, body));
	}

	@DeleteMapping("/auto-close/incidents/{id}")
	public ResponseEntity<Map<String, Object>> deleteAutoCloseIncident(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Incident auto-close rule deleted", helpdeskService.deleteAutoClose(false, id));
	}

	@GetMapping("/auto-close/problems")
	public ResponseEntity<Map<String, Object>> listAutoCloseProblems(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listAutoClose(true, company));
	}

	@PostMapping("/auto-close/problems")
	public ResponseEntity<Map<String, Object>> createAutoCloseProblem(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Problem auto-close rule created", helpdeskService.createAutoClose(true, body));
	}

	@DeleteMapping("/auto-close/problems/{id}")
	public ResponseEntity<Map<String, Object>> deleteAutoCloseProblem(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Problem auto-close rule deleted", helpdeskService.deleteAutoClose(true, id));
	}

	// ---- SLA Configuration ----

	@GetMapping("/sla/incidents")
	public ResponseEntity<Map<String, Object>> listIncidentSlas(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listResolutionSlas(false, company));
	}

	@PostMapping("/sla/incidents")
	public ResponseEntity<Map<String, Object>> createIncidentSla(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Incident SLA created", helpdeskService.createResolutionSla(false, body));
	}

	@PutMapping("/sla/incidents/{id}")
	public ResponseEntity<Map<String, Object>> updateIncidentSla(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Incident SLA updated", helpdeskService.updateResolutionSla(false, id, body));
	}

	@DeleteMapping("/sla/incidents/{id}")
	public ResponseEntity<Map<String, Object>> deleteIncidentSla(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Incident SLA deleted", helpdeskService.deleteResolutionSla(false, id));
	}

	@GetMapping("/sla/response")
	public ResponseEntity<Map<String, Object>> listResponseSlas(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listResponseSlas(false, company));
	}

	@PostMapping("/sla/response")
	public ResponseEntity<Map<String, Object>> createResponseSla(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Response SLA created", helpdeskService.createResponseSla(false, body));
	}

	@PutMapping("/sla/response/{id}")
	public ResponseEntity<Map<String, Object>> updateResponseSla(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Response SLA updated", helpdeskService.updateResponseSla(false, id, body));
	}

	@DeleteMapping("/sla/response/{id}")
	public ResponseEntity<Map<String, Object>> deleteResponseSla(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Response SLA deleted", helpdeskService.deleteResponseSla(false, id));
	}

	@GetMapping("/sla/service-requests")
	public ResponseEntity<Map<String, Object>> listSrSlas(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listResolutionSlas(true, company));
	}

	@PostMapping("/sla/service-requests")
	public ResponseEntity<Map<String, Object>> createSrSla(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Service request SLA created", helpdeskService.createResolutionSla(true, body));
	}

	@PutMapping("/sla/service-requests/{id}")
	public ResponseEntity<Map<String, Object>> updateSrSla(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Service request SLA updated", helpdeskService.updateResolutionSla(true, id, body));
	}

	@DeleteMapping("/sla/service-requests/{id}")
	public ResponseEntity<Map<String, Object>> deleteSrSla(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Service request SLA deleted", helpdeskService.deleteResolutionSla(true, id));
	}

	@GetMapping("/sla/sr-response")
	public ResponseEntity<Map<String, Object>> listSrResponseSlas(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listResponseSlas(true, company));
	}

	@PostMapping("/sla/sr-response")
	public ResponseEntity<Map<String, Object>> createSrResponseSla(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("Service request response SLA created", helpdeskService.createResponseSla(true, body));
	}

	@PutMapping("/sla/sr-response/{id}")
	public ResponseEntity<Map<String, Object>> updateSrResponseSla(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Service request response SLA updated", helpdeskService.updateResponseSla(true, id, body));
	}

	@DeleteMapping("/sla/sr-response/{id}")
	public ResponseEntity<Map<String, Object>> deleteSrResponseSla(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("Service request response SLA deleted", helpdeskService.deleteResponseSla(true, id));
	}

	@GetMapping("/sla/hold-time")
	public ResponseEntity<Map<String, Object>> getHoldTimePolicy(HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okData(helpdeskService.getHoldTimePolicy());
	}

	@PutMapping("/sla/hold-time")
	public ResponseEntity<Map<String, Object>> updateHoldTimePolicy(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("SLA hold time policy updated", helpdeskService.updateHoldTimePolicy(body));
	}

	@GetMapping("/sla/percentages")
	public ResponseEntity<Map<String, Object>> listSlaPercentages(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listSlaPercentages(company));
	}

	@PostMapping("/sla/percentages")
	public ResponseEntity<Map<String, Object>> createSlaPercentage(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("SLA percentage created", helpdeskService.createSlaPercentage(body));
	}

	@PutMapping("/sla/percentages/{id}")
	public ResponseEntity<Map<String, Object>> updateSlaPercentage(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("SLA percentage updated", helpdeskService.updateSlaPercentage(id, body));
	}

	@DeleteMapping("/sla/percentages/{id}")
	public ResponseEntity<Map<String, Object>> deleteSlaPercentage(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("SLA percentage deleted", helpdeskService.deleteSlaPercentage(id));
	}

	@GetMapping("/sla/calendar")
	public ResponseEntity<Map<String, Object>> listSlaCalendar(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listSlaCalendar(company));
	}

	@PostMapping("/sla/calendar")
	public ResponseEntity<Map<String, Object>> createSlaCalendar(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return createdData("SLA calendar holiday created", helpdeskService.createSlaCalendar(body));
	}

	@PutMapping("/sla/calendar/{id}")
	public ResponseEntity<Map<String, Object>> updateSlaCalendar(
			@PathVariable("id") int id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("SLA calendar holiday updated", helpdeskService.updateSlaCalendar(id, body));
	}

	@DeleteMapping("/sla/calendar/{id}")
	public ResponseEntity<Map<String, Object>> deleteSlaCalendar(
			@PathVariable("id") int id, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("SLA calendar holiday deleted", helpdeskService.deleteSlaCalendar(id));
	}

	@GetMapping("/sla/week-schedule")
	public ResponseEntity<Map<String, Object>> listSlaWeekSchedules(
			@RequestParam(value = "company", required = false) String company, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okItems(helpdeskService.listSlaWeekSchedules(company));
	}

	@PutMapping("/sla/week-schedule")
	public ResponseEntity<Map<String, Object>> upsertSlaWeekSchedule(
			@RequestBody Map<String, Object> body, HttpServletRequest request) {
		MobileRoleGuard.requireAdmin(request);
		return okMessage("SLA week schedule saved", helpdeskService.upsertSlaWeekSchedule(body));
	}
}
