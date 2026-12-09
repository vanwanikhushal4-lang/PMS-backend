package com.velox.itsm.api;

import static com.velox.itsm.api.MobileAdminSupport.deletedId;
import static com.velox.itsm.api.MobileAdminSupport.formatDuration;
import static com.velox.itsm.api.MobileAdminSupport.hasField;
import static com.velox.itsm.api.MobileAdminSupport.nextId;
import static com.velox.itsm.api.MobileAdminSupport.optField;
import static com.velox.itsm.api.MobileAdminSupport.optInt;
import static com.velox.itsm.api.MobileAdminSupport.reqField;
import static com.velox.itsm.api.MobileAdminSupport.requireEntity;
import static com.velox.itsm.api.MobileAdminSupport.totalSeconds;
import static com.velox.itsm.api.MobileApiResponses.nonEmptyOr;
import static com.velox.itsm.api.MobileApiResponses.trim;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.hibernate.Query;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.velox.itsm.model.AUTO_ASSIGN_TICKET;
import com.velox.itsm.model.ESCALATION_MASTER;
import com.velox.itsm.model.ESCALATION_MATRIX;
import com.velox.itsm.model.Group_master2;
import com.velox.itsm.model.auto_close_details;
import com.velox.itsm.model.auto_close_problem_details;
import com.velox.itsm.model.categorymaster;
import com.velox.itsm.model.esc_master;
import com.velox.itsm.model.hold_time;
import com.velox.itsm.model.prioritymaster;
import com.velox.itsm.model.problemcategorymaster;
import com.velox.itsm.model.request_mode_master;
import com.velox.itsm.model.responseslamaster;
import com.velox.itsm.model.service_request_response_sla_master;
import com.velox.itsm.model.service_request_sla_master;
import com.velox.itsm.model.servicecataloguemaster;
import com.velox.itsm.model.servicerequestflow;
import com.velox.itsm.model.severitymaster;
import com.velox.itsm.model.sla_calender_master;
import com.velox.itsm.model.sla_master;
import com.velox.itsm.model.sla_percentage_master;
import com.velox.itsm.model.sla_week_scheduler;
import com.velox.itsm.model.subjectmaster;
import com.velox.itsm.model.ticket_tag_master;

/**
 * Admin CRUD service for Helpdesk masters, service catalogue, escalation matrix, auto-rules, and SLA configuration.
 */
@Service
@Transactional
public class MobileAdminHelpdeskService {

	private final SessionFactory sessionFactory;

	public MobileAdminHelpdeskService(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	// ---- Categories ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listCategories(String company) {
		List<categorymaster> rows = queryByCompany("categorymaster", "COMPANY", "CAT_ID", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (categorymaster c : rows) {
			items.add(toCategoryMap(c));
		}
		return items;
	}

	public Map<String, Object> createCategory(Map<String, Object> body) {
		categorymaster c = new categorymaster();
		c.setCAT_ID(nextId(currentSession(), "categorymaster", "CAT_ID"));
		c.setCOMPANY(reqField(body, "company"));
		c.setCAT_NAME(reqField(body, "category"));
		c.setSUB_CATEGORY1(optField(body, "subCategory1", "NA"));
		c.setSUB_CATEGORY2(optField(body, "subCategory2", "NA"));
		c.setPRIORITY(optField(body, "priority", "Medium"));
		c.setSEVERITY(optField(body, "severity", "Medium"));
		currentSession().save(c);
		return toCategoryMap(c);
	}

	public Map<String, Object> updateCategory(int id, Map<String, Object> body) {
		categorymaster c = requireEntity(currentSession(), categorymaster.class, id, "Category not found");
		if (hasField(body, "company")) c.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "category")) c.setCAT_NAME(reqField(body, "category"));
		if (hasField(body, "subCategory1")) c.setSUB_CATEGORY1(optField(body, "subCategory1", "NA"));
		if (hasField(body, "subCategory2")) c.setSUB_CATEGORY2(optField(body, "subCategory2", "NA"));
		if (hasField(body, "priority")) c.setPRIORITY(optField(body, "priority", "Medium"));
		if (hasField(body, "severity")) c.setSEVERITY(optField(body, "severity", "Medium"));
		currentSession().update(c);
		return toCategoryMap(c);
	}

	public Map<String, Object> deleteCategory(int id) {
		categorymaster c = requireEntity(currentSession(), categorymaster.class, id, "Category not found");
		currentSession().delete(c);
		return deletedId(id);
	}

	// ---- Problem Categories ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listProblemCategories() {
		List<problemcategorymaster> rows = currentSession()
				.createQuery("FROM problemcategorymaster ORDER BY PCAT_ID DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (problemcategorymaster pc : rows) {
			items.add(toProblemCategoryMap(pc));
		}
		return items;
	}

	public Map<String, Object> createProblemCategory(Map<String, Object> body) {
		problemcategorymaster pc = new problemcategorymaster();
		pc.setPCAT_ID(nextId(currentSession(), "problemcategorymaster", "PCAT_ID"));
		pc.setPCAT_NAME(reqField(body, "category"));
		pc.setPSUB_CAT1(optField(body, "subCategory1", "NA"));
		pc.setPSUB_CAT2(optField(body, "subCategory2", "NA"));
		currentSession().save(pc);
		return toProblemCategoryMap(pc);
	}

	public Map<String, Object> deleteProblemCategory(int id) {
		problemcategorymaster pc = requireEntity(currentSession(), problemcategorymaster.class, id,
				"Problem category not found");
		currentSession().delete(pc);
		return deletedId(id);
	}

	// ---- Subjects ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listSubjects(String company) {
		List<subjectmaster> rows = queryByCompany("subjectmaster", "COMPANY", "SUB_ID", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (subjectmaster s : rows) {
			items.add(toSubjectMap(s));
		}
		return items;
	}

	public Map<String, Object> createSubject(Map<String, Object> body) {
		subjectmaster s = new subjectmaster();
		s.setSUB_ID(nextId(currentSession(), "subjectmaster", "SUB_ID"));
		s.setCOMPANY(reqField(body, "company"));
		s.setCAT_NAME(reqField(body, "category"));
		s.setSUB_CATEGORY1(optField(body, "subCategory1", "NA"));
		s.setSUB_CATEGORY2(optField(body, "subCategory2", "NA"));
		s.setSUBJECT(reqField(body, "subject"));
		currentSession().save(s);
		return toSubjectMap(s);
	}

	public Map<String, Object> updateSubject(int id, Map<String, Object> body) {
		subjectmaster s = requireEntity(currentSession(), subjectmaster.class, id, "Subject not found");
		if (hasField(body, "company")) s.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "category")) s.setCAT_NAME(reqField(body, "category"));
		if (hasField(body, "subCategory1")) s.setSUB_CATEGORY1(optField(body, "subCategory1", "NA"));
		if (hasField(body, "subCategory2")) s.setSUB_CATEGORY2(optField(body, "subCategory2", "NA"));
		if (hasField(body, "subject")) s.setSUBJECT(reqField(body, "subject"));
		currentSession().update(s);
		return toSubjectMap(s);
	}

	public Map<String, Object> deleteSubject(int id) {
		subjectmaster s = requireEntity(currentSession(), subjectmaster.class, id, "Subject not found");
		currentSession().delete(s);
		return deletedId(id);
	}

	// ---- Groups ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listGroups(String company) {
		List<Group_master2> rows = queryByCompany("Group_master2", "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (Group_master2 g : rows) {
			items.add(toGroupMap(g));
		}
		return items;
	}

	public Map<String, Object> createGroup(Map<String, Object> body) {
		Group_master2 g = new Group_master2();
		g.setSR_NO(nextId(currentSession(), "Group_master2", "SR_NO"));
		g.setCOMPANY(reqField(body, "company"));
		g.setGROUP_NAME(reqField(body, "groupName"));
		currentSession().save(g);
		return toGroupMap(g);
	}

	public Map<String, Object> updateGroup(int id, Map<String, Object> body) {
		Group_master2 g = requireEntity(currentSession(), Group_master2.class, id, "Group not found");
		if (hasField(body, "company")) g.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "groupName")) g.setGROUP_NAME(reqField(body, "groupName"));
		currentSession().update(g);
		return toGroupMap(g);
	}

	public Map<String, Object> deleteGroup(int id) {
		Group_master2 g = requireEntity(currentSession(), Group_master2.class, id, "Group not found");
		currentSession().delete(g);
		return deletedId(id);
	}

	// ---- Priorities ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listPriorities(String company) {
		List<prioritymaster> rows = queryByCompany("prioritymaster", "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (prioritymaster p : rows) {
			items.add(toPriorityMap(p));
		}
		return items;
	}

	public Map<String, Object> createPriority(Map<String, Object> body) {
		prioritymaster p = new prioritymaster();
		p.setSR_NO(nextId(currentSession(), "prioritymaster", "SR_NO"));
		p.setCOMPANY(reqField(body, "company"));
		p.setPRIORITY(reqField(body, "priority"));
		currentSession().save(p);
		return toPriorityMap(p);
	}

	public Map<String, Object> updatePriority(int id, Map<String, Object> body) {
		prioritymaster p = requireEntity(currentSession(), prioritymaster.class, id, "Priority not found");
		if (hasField(body, "company")) p.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "priority")) p.setPRIORITY(reqField(body, "priority"));
		currentSession().update(p);
		return toPriorityMap(p);
	}

	public Map<String, Object> deletePriority(int id) {
		prioritymaster p = requireEntity(currentSession(), prioritymaster.class, id, "Priority not found");
		currentSession().delete(p);
		return deletedId(id);
	}

	// ---- Severities ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listSeverities(String company) {
		List<severitymaster> rows = queryByCompany("severitymaster", "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (severitymaster s : rows) {
			items.add(toSeverityMap(s));
		}
		return items;
	}

	public Map<String, Object> createSeverity(Map<String, Object> body) {
		severitymaster s = new severitymaster();
		s.setSR_NO(nextId(currentSession(), "severitymaster", "SR_NO"));
		s.setCOMPANY(reqField(body, "company"));
		s.setSEVERITY(reqField(body, "severity"));
		currentSession().save(s);
		return toSeverityMap(s);
	}

	public Map<String, Object> updateSeverity(int id, Map<String, Object> body) {
		severitymaster s = requireEntity(currentSession(), severitymaster.class, id, "Severity not found");
		if (hasField(body, "company")) s.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "severity")) s.setSEVERITY(reqField(body, "severity"));
		currentSession().update(s);
		return toSeverityMap(s);
	}

	public Map<String, Object> deleteSeverity(int id) {
		severitymaster s = requireEntity(currentSession(), severitymaster.class, id, "Severity not found");
		currentSession().delete(s);
		return deletedId(id);
	}

	// ---- Request Modes ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listRequestModes(String company) {
		List<request_mode_master> rows = queryByCompany("request_mode_master", "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (request_mode_master r : rows) {
			items.add(toRequestModeMap(r));
		}
		return items;
	}

	public Map<String, Object> createRequestMode(Map<String, Object> body) {
		request_mode_master r = new request_mode_master();
		r.setSR_NO(nextId(currentSession(), "request_mode_master", "SR_NO"));
		r.setCOMPANY(reqField(body, "company"));
		r.setREQUEST_MODE(reqField(body, "requestMode"));
		currentSession().save(r);
		return toRequestModeMap(r);
	}

	public Map<String, Object> updateRequestMode(int id, Map<String, Object> body) {
		request_mode_master r = requireEntity(currentSession(), request_mode_master.class, id, "Request mode not found");
		if (hasField(body, "company")) r.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "requestMode")) r.setREQUEST_MODE(reqField(body, "requestMode"));
		currentSession().update(r);
		return toRequestModeMap(r);
	}

	public Map<String, Object> deleteRequestMode(int id) {
		request_mode_master r = requireEntity(currentSession(), request_mode_master.class, id, "Request mode not found");
		currentSession().delete(r);
		return deletedId(id);
	}

	// ---- Ticket Tags ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listTicketTags(String company) {
		List<ticket_tag_master> rows = queryByCompany("ticket_tag_master", "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (ticket_tag_master t : rows) {
			items.add(toTicketTagMap(t));
		}
		return items;
	}

	public Map<String, Object> createTicketTag(Map<String, Object> body) {
		ticket_tag_master t = new ticket_tag_master();
		t.setSR_NO(nextId(currentSession(), "ticket_tag_master", "SR_NO"));
		t.setCOMPANY(reqField(body, "company"));
		t.setDEPARTMENT(reqField(body, "department"));
		t.setTICKET_TAG(reqField(body, "ticketTag"));
		currentSession().save(t);
		return toTicketTagMap(t);
	}

	public Map<String, Object> updateTicketTag(int id, Map<String, Object> body) {
		ticket_tag_master t = requireEntity(currentSession(), ticket_tag_master.class, id, "Ticket tag not found");
		if (hasField(body, "company")) t.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "department")) t.setDEPARTMENT(reqField(body, "department"));
		if (hasField(body, "ticketTag")) t.setTICKET_TAG(reqField(body, "ticketTag"));
		currentSession().update(t);
		return toTicketTagMap(t);
	}

	public Map<String, Object> deleteTicketTag(int id) {
		ticket_tag_master t = requireEntity(currentSession(), ticket_tag_master.class, id, "Ticket tag not found");
		currentSession().delete(t);
		return deletedId(id);
	}

	// ---- Service Catalogue & Flows ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listServiceCatalogue(String company) {
		List<servicecataloguemaster> rows = queryByCompany("servicecataloguemaster", "COMPANY", "SUB_ID", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (servicecataloguemaster sc : rows) {
			items.add(toServiceCatalogueMap(sc));
		}
		return items;
	}

	public Map<String, Object> createServiceCatalogue(Map<String, Object> body) {
		servicecataloguemaster sc = new servicecataloguemaster();
		sc.setSUB_ID(nextId(currentSession(), "servicecataloguemaster", "SUB_ID"));
		sc.setCOMPANY(reqField(body, "company"));
		sc.setCAT_NAME(reqField(body, "category"));
		sc.setSUB_CATEGORY1(optField(body, "subCategory1", "NA"));
		sc.setSUB_CATEGORY2(optField(body, "subCategory2", "NA"));
		sc.setSUBJECT(reqField(body, "subject"));
		sc.setPRIORITY(optField(body, "priority", "Medium"));
		sc.setSEVERITY(optField(body, "severity", "Medium"));
		sc.setSERVICE_REQUEST_TYPE(optField(body, "serviceRequestType", "NA"));
		sc.setGROUP_NAME(optField(body, "groupName", "NA"));
		sc.setAPPROVAL_LEVEL(optField(body, "approvalLevel", "0"));
		sc.setLEVEL_ONE_DESIGNATION(optField(body, "levelOneDesignation", "NA"));
		sc.setLEVEL_TWO_DESIGNATION(optField(body, "levelTwoDesignation", "NA"));
		sc.setREQUEST_COST(optField(body, "requestCost", "0"));
		sc.setSUBJECT_TYPE_CHECK(optField(body, "subjectType", "Service Request"));
		currentSession().save(sc);
		return toServiceCatalogueMap(sc);
	}

	public Map<String, Object> updateServiceCatalogue(int id, Map<String, Object> body) {
		servicecataloguemaster sc = requireEntity(currentSession(), servicecataloguemaster.class, id,
				"Service catalogue item not found");
		if (hasField(body, "company")) sc.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "category")) sc.setCAT_NAME(reqField(body, "category"));
		if (hasField(body, "subCategory1")) sc.setSUB_CATEGORY1(optField(body, "subCategory1", "NA"));
		if (hasField(body, "subCategory2")) sc.setSUB_CATEGORY2(optField(body, "subCategory2", "NA"));
		if (hasField(body, "subject")) sc.setSUBJECT(reqField(body, "subject"));
		if (hasField(body, "priority")) sc.setPRIORITY(optField(body, "priority", "Medium"));
		if (hasField(body, "severity")) sc.setSEVERITY(optField(body, "severity", "Medium"));
		if (hasField(body, "serviceRequestType")) sc.setSERVICE_REQUEST_TYPE(optField(body, "serviceRequestType", "NA"));
		if (hasField(body, "groupName")) sc.setGROUP_NAME(optField(body, "groupName", "NA"));
		if (hasField(body, "approvalLevel")) sc.setAPPROVAL_LEVEL(optField(body, "approvalLevel", "0"));
		if (hasField(body, "levelOneDesignation")) sc.setLEVEL_ONE_DESIGNATION(optField(body, "levelOneDesignation", "NA"));
		if (hasField(body, "levelTwoDesignation")) sc.setLEVEL_TWO_DESIGNATION(optField(body, "levelTwoDesignation", "NA"));
		if (hasField(body, "requestCost")) sc.setREQUEST_COST(optField(body, "requestCost", "0"));
		if (hasField(body, "subjectType")) sc.setSUBJECT_TYPE_CHECK(optField(body, "subjectType", "Service Request"));
		currentSession().update(sc);
		return toServiceCatalogueMap(sc);
	}

	public Map<String, Object> deleteServiceCatalogue(int id) {
		servicecataloguemaster sc = requireEntity(currentSession(), servicecataloguemaster.class, id,
				"Service catalogue item not found");
		currentSession().delete(sc);
		return deletedId(id);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listServiceRequestFlows(String company) {
		List<servicerequestflow> rows = queryByCompany("servicerequestflow", "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (servicerequestflow f : rows) {
			items.add(toServiceRequestFlowMap(f));
		}
		return items;
	}

	public Map<String, Object> createServiceRequestFlow(Map<String, Object> body) {
		servicerequestflow f = new servicerequestflow();
		f.setSR_NO(nextId(currentSession(), "servicerequestflow", "SR_NO"));
		f.setCOMPANY(reqField(body, "company"));
		f.setREQUEST(reqField(body, "requestName"));
		f.setDESIGNATION(reqField(body, "designation"));
		f.setAPPROVER_NAME(reqField(body, "approverName"));
		f.setDEPARTMENT(optField(body, "department", "NA"));
		currentSession().save(f);
		return toServiceRequestFlowMap(f);
	}

	public Map<String, Object> updateServiceRequestFlow(int id, Map<String, Object> body) {
		servicerequestflow f = requireEntity(currentSession(), servicerequestflow.class, id,
				"Service request flow not found");
		if (hasField(body, "company")) f.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "requestName")) f.setREQUEST(reqField(body, "requestName"));
		if (hasField(body, "designation")) f.setDESIGNATION(reqField(body, "designation"));
		if (hasField(body, "approverName")) f.setAPPROVER_NAME(reqField(body, "approverName"));
		if (hasField(body, "department")) f.setDEPARTMENT(optField(body, "department", "NA"));
		currentSession().update(f);
		return toServiceRequestFlowMap(f);
	}

	public Map<String, Object> deleteServiceRequestFlow(int id) {
		servicerequestflow f = requireEntity(currentSession(), servicerequestflow.class, id,
				"Service request flow not found");
		currentSession().delete(f);
		return deletedId(id);
	}

	// ---- Ticket Owners & Escalation Matrix ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listTicketOwners(String company) {
		List<ESCALATION_MASTER> rows = queryByCompany("ESCALATION_MASTER", "COMPANY_NAME", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (ESCALATION_MASTER em : rows) {
			items.add(toTicketOwnerMap(em));
		}
		return items;
	}

	public Map<String, Object> createTicketOwner(Map<String, Object> body) {
		ESCALATION_MASTER em = new ESCALATION_MASTER();
		em.setSR_NO(nextId(currentSession(), "ESCALATION_MASTER", "SR_NO"));
		em.setCOMPANY_NAME(reqField(body, "company"));
		em.setBRANCH_NAME(reqField(body, "branch"));
		em.setCATEGORY(reqField(body, "category"));
		em.setOWN_NAME(reqField(body, "ownerName"));
		em.setOWN_EMAIL(optField(body, "ownerEmail", ""));
		em.setOWN_MOBILE(optField(body, "ownerMobile", ""));
		em.setES1_NAME(optField(body, "escalation1Name", ""));
		em.setES1_EMAIL(optField(body, "escalation1Email", ""));
		em.setES1_MOBILE(optField(body, "escalation1Mobile", ""));
		em.setES2_NAME(optField(body, "escalation2Name", ""));
		em.setES2_EMAIL(optField(body, "escalation2Email", ""));
		em.setES2_MOBILE(optField(body, "escalation2Mobile", ""));
		em.setES3_NAME(optField(body, "escalation3Name", ""));
		em.setES3_EMAIL(optField(body, "escalation3Email", ""));
		em.setES3_MOBILE(optField(body, "escalation3Mobile", ""));
		currentSession().save(em);
		return toTicketOwnerMap(em);
	}

	public Map<String, Object> deleteTicketOwner(int id) {
		ESCALATION_MASTER em = requireEntity(currentSession(), ESCALATION_MASTER.class, id,
				"Ticket owner entry not found");
		currentSession().delete(em);
		return deletedId(id);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listEscalationMatrix(String company) {
		List<ESCALATION_MATRIX> rows = queryByCompany("ESCALATION_MATRIX", "COMPANY_NAME", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (ESCALATION_MATRIX mx : rows) {
			items.add(toEscalationMatrixMap(mx));
		}
		return items;
	}

	public Map<String, Object> createEscalationMatrix(Map<String, Object> body) {
		ESCALATION_MATRIX mx = new ESCALATION_MATRIX();
		mx.setSR_NO(nextId(currentSession(), "ESCALATION_MATRIX", "SR_NO"));
		mx.setCOMPANY_NAME(reqField(body, "company"));
		mx.setBRANCH_NAME(reqField(body, "branch"));
		mx.setCATEGORY(reqField(body, "category"));
		mx.setPRIORITY(reqField(body, "priority"));
		mx.setSEND_MAIL(optField(body, "sendMail", "No"));
		mx.setSEND_SMS(optField(body, "sendSms", "No"));
		mx.setOWN_NAME(optField(body, "ownerName", ""));
		mx.setOWN_EMAIL(optField(body, "ownerEmail", ""));
		mx.setOWN_MOBILE(optField(body, "ownerMobile", ""));
		mx.setOWN_TIME(optField(body, "ownerTime", "0"));
		mx.setOWN_TIME_FORMAT(optField(body, "ownerTimeFormat", "Hours"));
		mx.setOWN_TIME_SEC(optField(body, "ownerTimeSec", "0"));
		mx.setES1_NAME(optField(body, "escalation1Name", ""));
		mx.setES1_EMAIL(optField(body, "escalation1Email", ""));
		mx.setES1_MOBILE(optField(body, "escalation1Mobile", ""));
		mx.setES1_TIME(optField(body, "escalation1Time", "0"));
		mx.setES1_TIME_FORMAT(optField(body, "escalation1TimeFormat", "Hours"));
		mx.setES1_TIME_SEC(optField(body, "escalation1TimeSec", "0"));
		mx.setES2_NAME(optField(body, "escalation2Name", ""));
		mx.setES2_EMAIL(optField(body, "escalation2Email", ""));
		mx.setES2_MOBILE(optField(body, "escalation2Mobile", ""));
		mx.setES2_TIME(optField(body, "escalation2Time", "0"));
		mx.setES2_TIME_FORMAT(optField(body, "escalation2TimeFormat", "Hours"));
		mx.setES2_TIME_SEC(optField(body, "escalation2TimeSec", "0"));
		mx.setES3_NAME(optField(body, "escalation3Name", ""));
		mx.setES3_EMAIL(optField(body, "escalation3Email", ""));
		mx.setES3_MOBILE(optField(body, "escalation3Mobile", ""));
		mx.setES3_TIME(optField(body, "escalation3Time", "0"));
		mx.setES3_TIME_FORMAT(optField(body, "escalation3TimeFormat", "Hours"));
		mx.setES3_TIME_SEC(optField(body, "escalation3TimeSec", "0"));
		currentSession().save(mx);
		return toEscalationMatrixMap(mx);
	}

	public Map<String, Object> deleteEscalationMatrix(int id) {
		ESCALATION_MATRIX mx = requireEntity(currentSession(), ESCALATION_MATRIX.class, id,
				"Escalation matrix entry not found");
		currentSession().delete(mx);
		return deletedId(id);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listEscalations(String company) {
		List<esc_master> rows = queryByCompany("esc_master", "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (esc_master e : rows) {
			items.add(toEscMasterMap(e));
		}
		return items;
	}

	public Map<String, Object> createEscalation(Map<String, Object> body) {
		esc_master e = new esc_master();
		e.setSR_NO(nextId(currentSession(), "esc_master", "SR_NO"));
		e.setCOMPANY(reqField(body, "company"));
		e.setESCALATION_LEVEL(reqField(body, "escalationLevel"));
		e.setESCALATION_TIME(optField(body, "escalationTime", "0"));
		e.setPRIORITY_NAME(reqField(body, "priority"));
		e.setSEVERITY_NAME(optField(body, "severity", "Medium"));
		e.setMANAGEMENT_DESIGNATION(optField(body, "designation", "NA"));
		e.setMANAGEMENT_USERNAME(reqField(body, "username"));
		currentSession().save(e);
		return toEscMasterMap(e);
	}

	public Map<String, Object> deleteEscalation(int id) {
		esc_master e = requireEntity(currentSession(), esc_master.class, id, "Escalation rule not found");
		currentSession().delete(e);
		return deletedId(id);
	}

	// ---- Auto-Assign & Auto-Close ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listAutoAssign(String company) {
		List<AUTO_ASSIGN_TICKET> rows = queryByCompany("AUTO_ASSIGN_TICKET", "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (AUTO_ASSIGN_TICKET a : rows) {
			items.add(toAutoAssignMap(a));
		}
		return items;
	}

	public Map<String, Object> createAutoAssign(Map<String, Object> body) {
		AUTO_ASSIGN_TICKET a = new AUTO_ASSIGN_TICKET();
		a.setSR_NO(nextId(currentSession(), "AUTO_ASSIGN_TICKET", "SR_NO"));
		a.setCOMPANY(reqField(body, "company"));
		a.setCATEGORY(reqField(body, "category"));
		a.setPRIORITY(reqField(body, "priority"));
		a.setSEVERITY(optField(body, "severity", "Medium"));
		a.setAssign_To(reqField(body, "assignTo"));
		a.setGroup_Name(optField(body, "groupName", "NA"));
		a.setASSIGN_TIME(optField(body, "assignTime", "0"));
		currentSession().save(a);
		return toAutoAssignMap(a);
	}

	public Map<String, Object> deleteAutoAssign(int id) {
		AUTO_ASSIGN_TICKET a = requireEntity(currentSession(), AUTO_ASSIGN_TICKET.class, id,
				"Auto-assign rule not found");
		currentSession().delete(a);
		return deletedId(id);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listAutoClose(boolean problem, String company) {
		String entity = problem ? "auto_close_problem_details" : "auto_close_details";
		List<?> rows = queryByCompany(entity, "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (Object row : rows) {
			if (problem) {
				auto_close_problem_details ac = (auto_close_problem_details) row;
				items.add(autoCloseMap(ac.getSR_NO(), ac.getCOMPANY(), ac.getTICKET_STATUS(),
						ac.getTIME_FORMAT(), ac.getCLOSED_TIME(), ac.getCLOSED_REASON(), ac.getTOTAL_SEC()));
			} else {
				auto_close_details ac = (auto_close_details) row;
				items.add(autoCloseMap(ac.getSR_NO(), ac.getCOMPANY(), ac.getTICKET_STATUS(),
						ac.getTIME_FORMAT(), ac.getCLOSED_TIME(), ac.getCLOSED_REASON(), ac.getTOTAL_SEC()));
			}
		}
		return items;
	}

	public Map<String, Object> createAutoClose(boolean problem, Map<String, Object> body) {
		String company = reqField(body, "company");
		String ticketStatus = reqField(body, "ticketStatus");
		String timeFormat = optField(body, "timeFormat", "Days");
		String closedTime = reqField(body, "closedTime");
		String closedReason = optField(body, "closedReason", "Auto Closed");
		String totalSec = optField(body, "totalSec", "0");

		if (problem) {
			auto_close_problem_details ac = new auto_close_problem_details();
			ac.setSR_NO(nextId(currentSession(), "auto_close_problem_details", "SR_NO"));
			ac.setCOMPANY(company);
			ac.setTICKET_STATUS(ticketStatus);
			ac.setTIME_FORMAT(timeFormat);
			ac.setCLOSED_TIME(closedTime);
			ac.setCLOSED_REASON(closedReason);
			ac.setTOTAL_SEC(totalSec);
			currentSession().save(ac);
			return autoCloseMap(ac.getSR_NO(), company, ticketStatus, timeFormat, closedTime, closedReason, totalSec);
		}
		auto_close_details ac = new auto_close_details();
		ac.setSR_NO(nextId(currentSession(), "auto_close_details", "SR_NO"));
		ac.setCOMPANY(company);
		ac.setTICKET_STATUS(ticketStatus);
		ac.setTIME_FORMAT(timeFormat);
		ac.setCLOSED_TIME(closedTime);
		ac.setCLOSED_REASON(closedReason);
		ac.setTOTAL_SEC(totalSec);
		currentSession().save(ac);
		return autoCloseMap(ac.getSR_NO(), company, ticketStatus, timeFormat, closedTime, closedReason, totalSec);
	}

	public Map<String, Object> deleteAutoClose(boolean problem, int id) {
		if (problem) {
			auto_close_problem_details ac = requireEntity(currentSession(), auto_close_problem_details.class, id,
					"Problem auto-close rule not found");
			currentSession().delete(ac);
		} else {
			auto_close_details ac = requireEntity(currentSession(), auto_close_details.class, id,
					"Auto-close rule not found");
			currentSession().delete(ac);
		}
		return deletedId(id);
	}

	// ---- SLA Rules ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listResolutionSlas(boolean serviceRequest, String company) {
		String entity = serviceRequest ? "service_request_sla_master" : "sla_master";
		List<?> rows = queryByCompany(entity, "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (Object row : rows) {
			if (serviceRequest) {
				service_request_sla_master s = (service_request_sla_master) row;
				items.add(slaMap(s.getSR_NO(), s.getCOMPANY(), s.getPRIORITY_NAME(), s.getSEVERITY_NAME(),
						s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS(),
						s.getSERVICE_SLA_CALENDER_WEEK_STATUS(), s.getHOLDTIME_STATUS(),
						s.getSERVICE_REQUEST_TARGET_TIME(), s.getSERVICE_REQUEST_TARGET_ELAPSED_TIME()));
			} else {
				sla_master s = (sla_master) row;
				items.add(slaMap(s.getSR_NO(), s.getCOMPANY(), s.getPRIORITY_NAME(), s.getSEVERITY_NAME(),
						s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS(),
						s.getCALENDER_OR_WEEK_STATUS(), s.getHOLDTIME_STATUS(),
						s.getSLA_TARGET_DURATION(), s.getSLA_TARGET_ELAPSED_TIME()));
			}
		}
		return items;
	}

	public Map<String, Object> createResolutionSla(boolean serviceRequest, Map<String, Object> body) {
		String company = reqField(body, "company");
		String priority = reqField(body, "priority");
		String severity = reqField(body, "severity");
		int days = optInt(body, "days", 0);
		int hours = optInt(body, "hours", 0);
		int minutes = optInt(body, "minutes", 0);
		int seconds = optInt(body, "seconds", 0);
		String mode = optField(body, "calendarOrWeek", "Calendar");
		String holdStatus = optField(body, "holdTimeStatus", "Include");
		String duration = optField(body, "targetDuration", formatDuration(days, hours, minutes, seconds));
		String elapsed = optField(body, "targetElapsedSeconds", String.valueOf(totalSeconds(days, hours, minutes, seconds)));

		if (serviceRequest) {
			service_request_sla_master s = new service_request_sla_master();
			s.setSR_NO(nextId(currentSession(), "service_request_sla_master", "SR_NO"));
			s.setCOMPANY(company);
			s.setPRIORITY_NAME(priority);
			s.setSEVERITY_NAME(severity);
			s.setDAYS(days);
			s.setHOURS(hours);
			s.setMINUTES(minutes);
			s.setSECONDS(seconds);
			s.setSERVICE_SLA_CALENDER_WEEK_STATUS(mode);
			s.setHOLDTIME_STATUS(holdStatus);
			s.setSERVICE_REQUEST_TARGET_TIME(duration);
			s.setSERVICE_REQUEST_TARGET_ELAPSED_TIME(elapsed);
			currentSession().save(s);
			return slaMap(s.getSR_NO(), company, priority, severity, days, hours, minutes, seconds,
					mode, holdStatus, duration, elapsed);
		}
		sla_master s = new sla_master();
		s.setSR_NO(nextId(currentSession(), "sla_master", "SR_NO"));
		s.setCOMPANY(company);
		s.setPRIORITY_NAME(priority);
		s.setSEVERITY_NAME(severity);
		s.setDAYS(days);
		s.setHOURS(hours);
		s.setMINUTES(minutes);
		s.setSECONDS(seconds);
		s.setCALENDER_OR_WEEK_STATUS(mode);
		s.setHOLDTIME_STATUS(holdStatus);
		s.setSLA_TARGET_DURATION(duration);
		s.setSLA_TARGET_ELAPSED_TIME(elapsed);
		currentSession().save(s);
		return slaMap(s.getSR_NO(), company, priority, severity, days, hours, minutes, seconds,
				mode, holdStatus, duration, elapsed);
	}

	public Map<String, Object> updateResolutionSla(boolean serviceRequest, int id, Map<String, Object> body) {
		if (serviceRequest) {
			service_request_sla_master s = requireEntity(currentSession(), service_request_sla_master.class, id,
					"Service request SLA not found");
			if (hasField(body, "company")) s.setCOMPANY(reqField(body, "company"));
			if (hasField(body, "priority")) s.setPRIORITY_NAME(reqField(body, "priority"));
			if (hasField(body, "severity")) s.setSEVERITY_NAME(reqField(body, "severity"));
			if (hasField(body, "days")) s.setDAYS(optInt(body, "days", s.getDAYS()));
			if (hasField(body, "hours")) s.setHOURS(optInt(body, "hours", s.getHOURS()));
			if (hasField(body, "minutes")) s.setMINUTES(optInt(body, "minutes", s.getMINUTES()));
			if (hasField(body, "seconds")) s.setSECONDS(optInt(body, "seconds", s.getSECONDS()));
			if (hasField(body, "calendarOrWeek")) s.setSERVICE_SLA_CALENDER_WEEK_STATUS(optField(body, "calendarOrWeek", "Calendar"));
			if (hasField(body, "holdTimeStatus")) s.setHOLDTIME_STATUS(optField(body, "holdTimeStatus", "Include"));
			s.setSERVICE_REQUEST_TARGET_TIME(formatDuration(s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS()));
			s.setSERVICE_REQUEST_TARGET_ELAPSED_TIME(String.valueOf(totalSeconds(s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS())));
			currentSession().update(s);
			return slaMap(s.getSR_NO(), s.getCOMPANY(), s.getPRIORITY_NAME(), s.getSEVERITY_NAME(),
					s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS(),
					s.getSERVICE_SLA_CALENDER_WEEK_STATUS(), s.getHOLDTIME_STATUS(),
					s.getSERVICE_REQUEST_TARGET_TIME(), s.getSERVICE_REQUEST_TARGET_ELAPSED_TIME());
		}
		sla_master s = requireEntity(currentSession(), sla_master.class, id, "SLA rule not found");
		if (hasField(body, "company")) s.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "priority")) s.setPRIORITY_NAME(reqField(body, "priority"));
		if (hasField(body, "severity")) s.setSEVERITY_NAME(reqField(body, "severity"));
		if (hasField(body, "days")) s.setDAYS(optInt(body, "days", s.getDAYS()));
		if (hasField(body, "hours")) s.setHOURS(optInt(body, "hours", s.getHOURS()));
		if (hasField(body, "minutes")) s.setMINUTES(optInt(body, "minutes", s.getMINUTES()));
		if (hasField(body, "seconds")) s.setSECONDS(optInt(body, "seconds", s.getSECONDS()));
		if (hasField(body, "calendarOrWeek")) s.setCALENDER_OR_WEEK_STATUS(optField(body, "calendarOrWeek", "Calendar"));
		if (hasField(body, "holdTimeStatus")) s.setHOLDTIME_STATUS(optField(body, "holdTimeStatus", "Include"));
		s.setSLA_TARGET_DURATION(formatDuration(s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS()));
		s.setSLA_TARGET_ELAPSED_TIME(String.valueOf(totalSeconds(s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS())));
		currentSession().update(s);
		return slaMap(s.getSR_NO(), s.getCOMPANY(), s.getPRIORITY_NAME(), s.getSEVERITY_NAME(),
				s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS(),
				s.getCALENDER_OR_WEEK_STATUS(), s.getHOLDTIME_STATUS(),
				s.getSLA_TARGET_DURATION(), s.getSLA_TARGET_ELAPSED_TIME());
	}

	public Map<String, Object> deleteResolutionSla(boolean serviceRequest, int id) {
		if (serviceRequest) {
			service_request_sla_master s = requireEntity(currentSession(), service_request_sla_master.class, id,
					"Service request SLA not found");
			currentSession().delete(s);
		} else {
			sla_master s = requireEntity(currentSession(), sla_master.class, id, "SLA rule not found");
			currentSession().delete(s);
		}
		return deletedId(id);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listResponseSlas(boolean serviceRequest, String company) {
		String entity = serviceRequest ? "service_request_response_sla_master" : "responseslamaster";
		List<?> rows = queryByCompany(entity, "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (Object row : rows) {
			if (serviceRequest) {
				service_request_response_sla_master s = (service_request_response_sla_master) row;
				items.add(slaMap(s.getSR_NO(), s.getCOMPANY(), s.getPRIORITY_NAME(), s.getSEVERITY_NAME(),
						s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS(),
						s.getRESPONSE_SLA_CALENDER_WEEK_STATUS(), "",
						s.getRESPONSE_SLA_TARGET_DURATION(), s.getSLA_TARGET_ELAPSED_TIME()));
			} else {
				responseslamaster s = (responseslamaster) row;
				items.add(slaMap(s.getSR_NO(), s.getCOMPANY(), s.getPRIORITY_NAME(), s.getSEVERITY_NAME(),
						s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS(),
						s.getRESPONSE_SLA_CALENDER_WEEK_STATUS(), "",
						s.getRESPONSE_SLA_TARGET_DURATION(), s.getSLA_TARGET_ELAPSED_TIME()));
			}
		}
		return items;
	}

	public Map<String, Object> createResponseSla(boolean serviceRequest, Map<String, Object> body) {
		String company = reqField(body, "company");
		String priority = reqField(body, "priority");
		String severity = reqField(body, "severity");
		int days = optInt(body, "days", 0);
		int hours = optInt(body, "hours", 0);
		int minutes = optInt(body, "minutes", 0);
		int seconds = optInt(body, "seconds", 0);
		String mode = optField(body, "calendarOrWeek", "Calendar");
		String duration = optField(body, "targetDuration", formatDuration(days, hours, minutes, seconds));
		String elapsed = optField(body, "targetElapsedSeconds", String.valueOf(totalSeconds(days, hours, minutes, seconds)));

		if (serviceRequest) {
			service_request_response_sla_master s = new service_request_response_sla_master();
			s.setSR_NO(nextId(currentSession(), "service_request_response_sla_master", "SR_NO"));
			s.setCOMPANY(company);
			s.setPRIORITY_NAME(priority);
			s.setSEVERITY_NAME(severity);
			s.setDAYS(days);
			s.setHOURS(hours);
			s.setMINUTES(minutes);
			s.setSECONDS(seconds);
			s.setRESPONSE_SLA_CALENDER_WEEK_STATUS(mode);
			s.setRESPONSE_SLA_TARGET_DURATION(duration);
			s.setSLA_TARGET_ELAPSED_TIME(elapsed);
			currentSession().save(s);
			return slaMap(s.getSR_NO(), company, priority, severity, days, hours, minutes, seconds,
					mode, "", duration, elapsed);
		}
		responseslamaster s = new responseslamaster();
		s.setSR_NO(nextId(currentSession(), "responseslamaster", "SR_NO"));
		s.setCOMPANY(company);
		s.setPRIORITY_NAME(priority);
		s.setSEVERITY_NAME(severity);
		s.setDAYS(days);
		s.setHOURS(hours);
		s.setMINUTES(minutes);
		s.setSECONDS(seconds);
		s.setRESPONSE_SLA_CALENDER_WEEK_STATUS(mode);
		s.setRESPONSE_SLA_TARGET_DURATION(duration);
		s.setSLA_TARGET_ELAPSED_TIME(elapsed);
		currentSession().save(s);
		return slaMap(s.getSR_NO(), company, priority, severity, days, hours, minutes, seconds,
				mode, "", duration, elapsed);
	}

	public Map<String, Object> updateResponseSla(boolean serviceRequest, int id, Map<String, Object> body) {
		if (serviceRequest) {
			service_request_response_sla_master s = requireEntity(currentSession(),
					service_request_response_sla_master.class, id, "Service request response SLA not found");
			if (hasField(body, "company")) s.setCOMPANY(reqField(body, "company"));
			if (hasField(body, "priority")) s.setPRIORITY_NAME(reqField(body, "priority"));
			if (hasField(body, "severity")) s.setSEVERITY_NAME(reqField(body, "severity"));
			if (hasField(body, "days")) s.setDAYS(optInt(body, "days", s.getDAYS()));
			if (hasField(body, "hours")) s.setHOURS(optInt(body, "hours", s.getHOURS()));
			if (hasField(body, "minutes")) s.setMINUTES(optInt(body, "minutes", s.getMINUTES()));
			if (hasField(body, "seconds")) s.setSECONDS(optInt(body, "seconds", s.getSECONDS()));
			if (hasField(body, "calendarOrWeek")) s.setRESPONSE_SLA_CALENDER_WEEK_STATUS(optField(body, "calendarOrWeek", "Calendar"));
			s.setRESPONSE_SLA_TARGET_DURATION(formatDuration(s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS()));
			s.setSLA_TARGET_ELAPSED_TIME(String.valueOf(totalSeconds(s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS())));
			currentSession().update(s);
			return slaMap(s.getSR_NO(), s.getCOMPANY(), s.getPRIORITY_NAME(), s.getSEVERITY_NAME(),
					s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS(),
					s.getRESPONSE_SLA_CALENDER_WEEK_STATUS(), "",
					s.getRESPONSE_SLA_TARGET_DURATION(), s.getSLA_TARGET_ELAPSED_TIME());
		}
		responseslamaster s = requireEntity(currentSession(), responseslamaster.class, id,
				"Response SLA rule not found");
		if (hasField(body, "company")) s.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "priority")) s.setPRIORITY_NAME(reqField(body, "priority"));
		if (hasField(body, "severity")) s.setSEVERITY_NAME(reqField(body, "severity"));
		if (hasField(body, "days")) s.setDAYS(optInt(body, "days", s.getDAYS()));
		if (hasField(body, "hours")) s.setHOURS(optInt(body, "hours", s.getHOURS()));
		if (hasField(body, "minutes")) s.setMINUTES(optInt(body, "minutes", s.getMINUTES()));
		if (hasField(body, "seconds")) s.setSECONDS(optInt(body, "seconds", s.getSECONDS()));
		if (hasField(body, "calendarOrWeek")) s.setRESPONSE_SLA_CALENDER_WEEK_STATUS(optField(body, "calendarOrWeek", "Calendar"));
		s.setRESPONSE_SLA_TARGET_DURATION(formatDuration(s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS()));
		s.setSLA_TARGET_ELAPSED_TIME(String.valueOf(totalSeconds(s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS())));
		currentSession().update(s);
		return slaMap(s.getSR_NO(), s.getCOMPANY(), s.getPRIORITY_NAME(), s.getSEVERITY_NAME(),
				s.getDAYS(), s.getHOURS(), s.getMINUTES(), s.getSECONDS(),
				s.getRESPONSE_SLA_CALENDER_WEEK_STATUS(), "",
				s.getRESPONSE_SLA_TARGET_DURATION(), s.getSLA_TARGET_ELAPSED_TIME());
	}

	public Map<String, Object> deleteResponseSla(boolean serviceRequest, int id) {
		if (serviceRequest) {
			service_request_response_sla_master s = requireEntity(currentSession(),
					service_request_response_sla_master.class, id, "Service request response SLA not found");
			currentSession().delete(s);
		} else {
			responseslamaster s = requireEntity(currentSession(), responseslamaster.class, id,
					"Response SLA rule not found");
			currentSession().delete(s);
		}
		return deletedId(id);
	}

	// ---- Hold Time, SLA Percentage, SLA Calendar, SLA Week Scheduler ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getHoldTimePolicy() {
		List<hold_time> rows = currentSession().createQuery("FROM hold_time").list();
		String status = rows.isEmpty() ? "Include" : nonEmptyOr(rows.get(0).getHOLD_STATUS(), "Include");
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("holdStatus", status);
		return data;
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> updateHoldTimePolicy(Map<String, Object> body) {
		String status = reqField(body, "holdStatus");
		currentSession().createQuery("DELETE FROM hold_time").executeUpdate();
		hold_time ht = new hold_time();
		ht.setHOLD_STATUS(status);
		currentSession().save(ht);
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("holdStatus", status);
		return data;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listSlaPercentages(String company) {
		List<sla_percentage_master> rows = queryByCompany("sla_percentage_master", "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (sla_percentage_master sp : rows) {
			items.add(toSlaPercentageMap(sp));
		}
		return items;
	}

	public Map<String, Object> createSlaPercentage(Map<String, Object> body) {
		sla_percentage_master sp = new sla_percentage_master();
		sp.setSR_NO(nextId(currentSession(), "sla_percentage_master", "SR_NO"));
		sp.setCOMPANY(reqField(body, "company"));
		sp.setSLA_PERCENTAGE(reqField(body, "slaPercentage"));
		currentSession().save(sp);
		return toSlaPercentageMap(sp);
	}

	public Map<String, Object> updateSlaPercentage(int id, Map<String, Object> body) {
		sla_percentage_master sp = requireEntity(currentSession(), sla_percentage_master.class, id,
				"SLA percentage not found");
		if (hasField(body, "company")) sp.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "slaPercentage")) sp.setSLA_PERCENTAGE(reqField(body, "slaPercentage"));
		currentSession().update(sp);
		return toSlaPercentageMap(sp);
	}

	public Map<String, Object> deleteSlaPercentage(int id) {
		sla_percentage_master sp = requireEntity(currentSession(), sla_percentage_master.class, id,
				"SLA percentage not found");
		currentSession().delete(sp);
		return deletedId(id);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listSlaCalendar(String company) {
		List<sla_calender_master> rows = queryByCompany("sla_calender_master", "COMPANY_NAME", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (sla_calender_master cal : rows) {
			items.add(toSlaCalendarMap(cal));
		}
		return items;
	}

	public Map<String, Object> createSlaCalendar(Map<String, Object> body) {
		sla_calender_master cal = new sla_calender_master();
		cal.setSR_NO(nextId(currentSession(), "sla_calender_master", "SR_NO"));
		cal.setCOMPANY_NAME(reqField(body, "company"));
		cal.setC_NAME(reqField(body, "name"));
		cal.setC_DESCRIPTION(optField(body, "description", ""));
		cal.setC_DATE(reqField(body, "date"));
		currentSession().save(cal);
		return toSlaCalendarMap(cal);
	}

	public Map<String, Object> updateSlaCalendar(int id, Map<String, Object> body) {
		sla_calender_master cal = requireEntity(currentSession(), sla_calender_master.class, id,
				"SLA calendar entry not found");
		if (hasField(body, "company")) cal.setCOMPANY_NAME(reqField(body, "company"));
		if (hasField(body, "name")) cal.setC_NAME(reqField(body, "name"));
		if (hasField(body, "description")) cal.setC_DESCRIPTION(optField(body, "description", ""));
		if (hasField(body, "date")) cal.setC_DATE(reqField(body, "date"));
		currentSession().update(cal);
		return toSlaCalendarMap(cal);
	}

	public Map<String, Object> deleteSlaCalendar(int id) {
		sla_calender_master cal = requireEntity(currentSession(), sla_calender_master.class, id,
				"SLA calendar entry not found");
		currentSession().delete(cal);
		return deletedId(id);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listSlaWeekSchedules(String company) {
		List<sla_week_scheduler> rows = queryByCompany("sla_week_scheduler", "COMPANY_NAME", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (sla_week_scheduler ws : rows) {
			items.add(toWeekScheduleMap(ws));
		}
		return items;
	}

	@SuppressWarnings("unchecked")
	public Map<String, Object> upsertSlaWeekSchedule(Map<String, Object> body) {
		String company = reqField(body, "company");
		List<sla_week_scheduler> existing = currentSession()
				.createQuery("FROM sla_week_scheduler WHERE LOWER(COMPANY_NAME) = :company")
				.setParameter("company", company.toLowerCase(Locale.ROOT))
				.setMaxResults(1)
				.list();
		boolean isNew = existing.isEmpty();
		sla_week_scheduler ws = isNew ? new sla_week_scheduler() : existing.get(0);
		if (isNew) {
			ws.setSR_NO(nextId(currentSession(), "sla_week_scheduler", "SR_NO"));
			ws.setCOMPANY_NAME(company);
		}
		ws.setMONDAY_START_TIME(optField(body, "mondayStart", "09:00"));
		ws.setMONDAY_END_TIME(optField(body, "mondayEnd", "18:00"));
		ws.setMONDAY_ELAPSTIME(optField(body, "mondayElapsed", "09:00"));
		ws.setTUESDAY_START_TIME(optField(body, "tuesdayStart", "09:00"));
		ws.setTUESDAY_END_TIME(optField(body, "tuesdayEnd", "18:00"));
		ws.setTUESDAY_ELAPSTIME(optField(body, "tuesdayElapsed", "09:00"));
		ws.setWEDNESDAY_START_TIME(optField(body, "wednesdayStart", "09:00"));
		ws.setWEDNESDAY_END_TIME(optField(body, "wednesdayEnd", "18:00"));
		ws.setWEDNESDAY_ELAPSTIME(optField(body, "wednesdayElapsed", "09:00"));
		ws.setTHURSDAY_START_TIME(optField(body, "thursdayStart", "09:00"));
		ws.setTHURSDAY_END_TIME(optField(body, "thursdayEnd", "18:00"));
		ws.setTHURSDAY_ELAPSTIME(optField(body, "thursdayElapsed", "09:00"));
		ws.setFRIDAY_START_TIME(optField(body, "fridayStart", "09:00"));
		ws.setFRIDAY_END_TIME(optField(body, "fridayEnd", "18:00"));
		ws.setFRIDAY_ELAPSTIME(optField(body, "fridayElapsed", "09:00"));
		ws.setSATURDAY_START_TIME(optField(body, "saturdayStart", "OFF"));
		ws.setSATURDAY_END_TIME(optField(body, "saturdayEnd", "OFF"));
		ws.setSATURDAY_ELAPSTIME(optField(body, "saturdayElapsed", "00:00"));
		ws.setSUNDAY_START_TIME(optField(body, "sundayStart", "OFF"));
		ws.setSUNDAY_END_TIME(optField(body, "sundayEnd", "OFF"));
		ws.setSUNDAY_ELAPSTIME(optField(body, "sundayElapsed", "00:00"));
		currentSession().saveOrUpdate(ws);
		return toWeekScheduleMap(ws);
	}

	// ---- Helpers ----

	@SuppressWarnings("rawtypes")
	private List queryByCompany(String entity, String companyField, String idField, String companyFilter) {
		String comp = trim(companyFilter);
		StringBuilder hql = new StringBuilder("FROM ").append(entity).append(" WHERE 1=1 ");
		if (!comp.isEmpty()) {
			hql.append("AND LOWER(").append(companyField).append(") = :company ");
		}
		hql.append("ORDER BY ").append(idField).append(" DESC");
		Query q = currentSession().createQuery(hql.toString());
		if (!comp.isEmpty()) {
			q.setParameter("company", comp.toLowerCase(Locale.ROOT));
		}
		return q.list();
	}

	private static Map<String, Object> toCategoryMap(categorymaster c) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", c.getCAT_ID());
		map.put("company", nonEmptyOr(c.getCOMPANY(), ""));
		map.put("category", nonEmptyOr(c.getCAT_NAME(), ""));
		map.put("subCategory1", nonEmptyOr(c.getSUB_CATEGORY1(), "NA"));
		map.put("subCategory2", nonEmptyOr(c.getSUB_CATEGORY2(), "NA"));
		map.put("priority", nonEmptyOr(c.getPRIORITY(), "Medium"));
		map.put("severity", nonEmptyOr(c.getSEVERITY(), "Medium"));
		return map;
	}

	private static Map<String, Object> toProblemCategoryMap(problemcategorymaster pc) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", pc.getPCAT_ID());
		map.put("category", nonEmptyOr(pc.getPCAT_NAME(), ""));
		map.put("subCategory1", nonEmptyOr(pc.getPSUB_CAT1(), "NA"));
		map.put("subCategory2", nonEmptyOr(pc.getPSUB_CAT2(), "NA"));
		return map;
	}

	private static Map<String, Object> toSubjectMap(subjectmaster s) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", s.getSUB_ID());
		map.put("company", nonEmptyOr(s.getCOMPANY(), ""));
		map.put("category", nonEmptyOr(s.getCAT_NAME(), ""));
		map.put("subCategory1", nonEmptyOr(s.getSUB_CATEGORY1(), "NA"));
		map.put("subCategory2", nonEmptyOr(s.getSUB_CATEGORY2(), "NA"));
		map.put("subject", nonEmptyOr(s.getSUBJECT(), ""));
		return map;
	}

	private static Map<String, Object> toGroupMap(Group_master2 g) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", g.getSR_NO());
		map.put("company", nonEmptyOr(g.getCOMPANY(), ""));
		map.put("groupName", nonEmptyOr(g.getGROUP_NAME(), ""));
		return map;
	}

	private static Map<String, Object> toPriorityMap(prioritymaster p) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", p.getSR_NO());
		map.put("company", nonEmptyOr(p.getCOMPANY(), ""));
		map.put("priority", nonEmptyOr(p.getPRIORITY(), ""));
		return map;
	}

	private static Map<String, Object> toSeverityMap(severitymaster s) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", s.getSR_NO());
		map.put("company", nonEmptyOr(s.getCOMPANY(), ""));
		map.put("severity", nonEmptyOr(s.getSEVERITY(), ""));
		return map;
	}

	private static Map<String, Object> toRequestModeMap(request_mode_master r) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", r.getSR_NO());
		map.put("company", nonEmptyOr(r.getCOMPANY(), ""));
		map.put("requestMode", nonEmptyOr(r.getREQUEST_MODE(), ""));
		return map;
	}

	private static Map<String, Object> toTicketTagMap(ticket_tag_master t) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", t.getSR_NO());
		map.put("company", nonEmptyOr(t.getCOMPANY(), ""));
		map.put("department", nonEmptyOr(t.getDEPARTMENT(), ""));
		map.put("ticketTag", nonEmptyOr(t.getTICKET_TAG(), ""));
		return map;
	}

	private static Map<String, Object> toServiceCatalogueMap(servicecataloguemaster sc) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", sc.getSUB_ID());
		map.put("company", nonEmptyOr(sc.getCOMPANY(), ""));
		map.put("category", nonEmptyOr(sc.getCAT_NAME(), ""));
		map.put("subCategory1", nonEmptyOr(sc.getSUB_CATEGORY1(), "NA"));
		map.put("subCategory2", nonEmptyOr(sc.getSUB_CATEGORY2(), "NA"));
		map.put("subject", nonEmptyOr(sc.getSUBJECT(), ""));
		map.put("priority", nonEmptyOr(sc.getPRIORITY(), "Medium"));
		map.put("severity", nonEmptyOr(sc.getSEVERITY(), "Medium"));
		map.put("serviceRequestType", nonEmptyOr(sc.getSERVICE_REQUEST_TYPE(), "NA"));
		map.put("groupName", nonEmptyOr(sc.getGROUP_NAME(), "NA"));
		map.put("approvalLevel", nonEmptyOr(sc.getAPPROVAL_LEVEL(), "0"));
		map.put("levelOneDesignation", nonEmptyOr(sc.getLEVEL_ONE_DESIGNATION(), "NA"));
		map.put("levelTwoDesignation", nonEmptyOr(sc.getLEVEL_TWO_DESIGNATION(), "NA"));
		map.put("requestCost", nonEmptyOr(sc.getREQUEST_COST(), "0"));
		map.put("subjectType", nonEmptyOr(sc.getSUBJECT_TYPE_CHECK(), ""));
		return map;
	}

	private static Map<String, Object> toServiceRequestFlowMap(servicerequestflow f) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", f.getSR_NO());
		map.put("company", nonEmptyOr(f.getCOMPANY(), ""));
		map.put("requestName", nonEmptyOr(f.getREQUEST(), ""));
		map.put("designation", nonEmptyOr(f.getDESIGNATION(), ""));
		map.put("approverName", nonEmptyOr(f.getAPPROVER_NAME(), ""));
		map.put("department", nonEmptyOr(f.getDEPARTMENT(), "NA"));
		return map;
	}

	private static Map<String, Object> toTicketOwnerMap(ESCALATION_MASTER em) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", em.getSR_NO());
		map.put("company", nonEmptyOr(em.getCOMPANY_NAME(), ""));
		map.put("branch", nonEmptyOr(em.getBRANCH_NAME(), ""));
		map.put("category", nonEmptyOr(em.getCATEGORY(), ""));
		map.put("ownerName", nonEmptyOr(em.getOWN_NAME(), ""));
		map.put("ownerEmail", nonEmptyOr(em.getOWN_EMAIL(), ""));
		map.put("ownerMobile", nonEmptyOr(em.getOWN_MOBILE(), ""));
		map.put("escalation1Name", nonEmptyOr(em.getES1_NAME(), ""));
		map.put("escalation1Email", nonEmptyOr(em.getES1_EMAIL(), ""));
		map.put("escalation1Mobile", nonEmptyOr(em.getES1_MOBILE(), ""));
		map.put("escalation2Name", nonEmptyOr(em.getES2_NAME(), ""));
		map.put("escalation2Email", nonEmptyOr(em.getES2_EMAIL(), ""));
		map.put("escalation2Mobile", nonEmptyOr(em.getES2_MOBILE(), ""));
		map.put("escalation3Name", nonEmptyOr(em.getES3_NAME(), ""));
		map.put("escalation3Email", nonEmptyOr(em.getES3_EMAIL(), ""));
		map.put("escalation3Mobile", nonEmptyOr(em.getES3_MOBILE(), ""));
		return map;
	}

	private static Map<String, Object> toEscalationMatrixMap(ESCALATION_MATRIX mx) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", mx.getSR_NO());
		map.put("company", nonEmptyOr(mx.getCOMPANY_NAME(), ""));
		map.put("branch", nonEmptyOr(mx.getBRANCH_NAME(), ""));
		map.put("category", nonEmptyOr(mx.getCATEGORY(), ""));
		map.put("priority", nonEmptyOr(mx.getPRIORITY(), ""));
		map.put("sendMail", nonEmptyOr(mx.getSEND_MAIL(), "No"));
		map.put("sendSms", nonEmptyOr(mx.getSEND_SMS(), "No"));
		map.put("ownerName", nonEmptyOr(mx.getOWN_NAME(), ""));
		map.put("ownerTime", nonEmptyOr(mx.getOWN_TIME(), "0"));
		map.put("ownerTimeFormat", nonEmptyOr(mx.getOWN_TIME_FORMAT(), "Hours"));
		map.put("escalation1Name", nonEmptyOr(mx.getES1_NAME(), ""));
		map.put("escalation1Time", nonEmptyOr(mx.getES1_TIME(), "0"));
		map.put("escalation2Name", nonEmptyOr(mx.getES2_NAME(), ""));
		map.put("escalation2Time", nonEmptyOr(mx.getES2_TIME(), "0"));
		map.put("escalation3Name", nonEmptyOr(mx.getES3_NAME(), ""));
		map.put("escalation3Time", nonEmptyOr(mx.getES3_TIME(), "0"));
		return map;
	}

	private static Map<String, Object> toEscMasterMap(esc_master e) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", e.getSR_NO());
		map.put("company", nonEmptyOr(e.getCOMPANY(), ""));
		map.put("escalationLevel", nonEmptyOr(e.getESCALATION_LEVEL(), ""));
		map.put("escalationTime", nonEmptyOr(e.getESCALATION_TIME(), "0"));
		map.put("priority", nonEmptyOr(e.getPRIORITY_NAME(), ""));
		map.put("severity", nonEmptyOr(e.getSEVERITY_NAME(), ""));
		map.put("designation", nonEmptyOr(e.getMANAGEMENT_DESIGNATION(), ""));
		map.put("username", nonEmptyOr(e.getMANAGEMENT_USERNAME(), ""));
		return map;
	}

	private static Map<String, Object> toAutoAssignMap(AUTO_ASSIGN_TICKET a) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", a.getSR_NO());
		map.put("company", nonEmptyOr(a.getCOMPANY(), ""));
		map.put("category", nonEmptyOr(a.getCATEGORY(), ""));
		map.put("priority", nonEmptyOr(a.getPRIORITY(), ""));
		map.put("severity", nonEmptyOr(a.getSEVERITY(), ""));
		map.put("assignTo", nonEmptyOr(a.getAssign_To(), ""));
		map.put("groupName", nonEmptyOr(a.getGroup_Name(), "NA"));
		map.put("assignTime", nonEmptyOr(a.getASSIGN_TIME(), "0"));
		return map;
	}

	private static Map<String, Object> autoCloseMap(int id, String company, String status,
			String format, String closedTime, String reason, String totalSec) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", id);
		map.put("company", nonEmptyOr(company, ""));
		map.put("ticketStatus", nonEmptyOr(status, ""));
		map.put("timeFormat", nonEmptyOr(format, ""));
		map.put("closedTime", nonEmptyOr(closedTime, ""));
		map.put("closedReason", nonEmptyOr(reason, ""));
		map.put("totalSec", nonEmptyOr(totalSec, "0"));
		return map;
	}

	private static Map<String, Object> slaMap(int id, String company, String priority, String severity,
			int days, int hours, int minutes, int seconds, String mode, String holdStatus,
			String duration, String elapsed) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", id);
		map.put("company", nonEmptyOr(company, ""));
		map.put("priority", nonEmptyOr(priority, ""));
		map.put("severity", nonEmptyOr(severity, ""));
		map.put("days", days);
		map.put("hours", hours);
		map.put("minutes", minutes);
		map.put("seconds", seconds);
		map.put("calendarOrWeek", nonEmptyOr(mode, "Calendar"));
		if (!holdStatus.isEmpty()) {
			map.put("holdTimeStatus", holdStatus);
		}
		map.put("targetDuration", nonEmptyOr(duration, ""));
		map.put("targetElapsedSeconds", nonEmptyOr(elapsed, "0"));
		return map;
	}

	private static Map<String, Object> toSlaPercentageMap(sla_percentage_master sp) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", sp.getSR_NO());
		map.put("company", nonEmptyOr(sp.getCOMPANY(), ""));
		map.put("slaPercentage", nonEmptyOr(sp.getSLA_PERCENTAGE(), ""));
		return map;
	}

	private static Map<String, Object> toSlaCalendarMap(sla_calender_master cal) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", cal.getSR_NO());
		map.put("company", nonEmptyOr(cal.getCOMPANY_NAME(), ""));
		map.put("name", nonEmptyOr(cal.getC_NAME(), ""));
		map.put("description", nonEmptyOr(cal.getC_DESCRIPTION(), ""));
		map.put("date", nonEmptyOr(cal.getC_DATE(), ""));
		return map;
	}

	private static Map<String, Object> toWeekScheduleMap(sla_week_scheduler ws) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", ws.getSR_NO());
		map.put("company", nonEmptyOr(ws.getCOMPANY_NAME(), ""));
		map.put("mondayStart", nonEmptyOr(ws.getMONDAY_START_TIME(), ""));
		map.put("mondayEnd", nonEmptyOr(ws.getMONDAY_END_TIME(), ""));
		map.put("tuesdayStart", nonEmptyOr(ws.getTUESDAY_START_TIME(), ""));
		map.put("tuesdayEnd", nonEmptyOr(ws.getTUESDAY_END_TIME(), ""));
		map.put("wednesdayStart", nonEmptyOr(ws.getWEDNESDAY_START_TIME(), ""));
		map.put("wednesdayEnd", nonEmptyOr(ws.getWEDNESDAY_END_TIME(), ""));
		map.put("thursdayStart", nonEmptyOr(ws.getTHURSDAY_START_TIME(), ""));
		map.put("thursdayEnd", nonEmptyOr(ws.getTHURSDAY_END_TIME(), ""));
		map.put("fridayStart", nonEmptyOr(ws.getFRIDAY_START_TIME(), ""));
		map.put("fridayEnd", nonEmptyOr(ws.getFRIDAY_END_TIME(), ""));
		map.put("saturdayStart", nonEmptyOr(ws.getSATURDAY_START_TIME(), ""));
		map.put("saturdayEnd", nonEmptyOr(ws.getSATURDAY_END_TIME(), ""));
		map.put("sundayStart", nonEmptyOr(ws.getSUNDAY_START_TIME(), ""));
		map.put("sundayEnd", nonEmptyOr(ws.getSUNDAY_END_TIME(), ""));
		return map;
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}
}
