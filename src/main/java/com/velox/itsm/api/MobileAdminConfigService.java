package com.velox.itsm.api;

import static com.velox.itsm.api.MobileAdminSupport.deletedId;
import static com.velox.itsm.api.MobileAdminSupport.hasField;
import static com.velox.itsm.api.MobileAdminSupport.nextId;
import static com.velox.itsm.api.MobileAdminSupport.optField;
import static com.velox.itsm.api.MobileAdminSupport.optInt;
import static com.velox.itsm.api.MobileAdminSupport.reqField;
import static com.velox.itsm.api.MobileAdminSupport.requireEntity;
import static com.velox.itsm.api.MobileApiResponses.nonEmptyOr;
import static com.velox.itsm.api.MobileApiResponses.trim;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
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

import com.velox.itsm.model.ADD_MAIL_TEMPLATE;
import com.velox.itsm.model.AD_INTEGRATION;
import com.velox.itsm.model.EFORM_MAIL_TEMPLATE;
import com.velox.itsm.model.EMAIL_LISTENER;
import com.velox.itsm.model.VROPS_INTEGRATION;
import com.velox.itsm.model.category_template_master;
import com.velox.itsm.model.mail_config;
import com.velox.itsm.model.mailconfigset;
import com.velox.itsm.model.outage_master;
import com.velox.itsm.model.prioritytemplatemaster;
import com.velox.itsm.model.sms_config;
import com.velox.itsm.model.templatemaster;
import com.velox.itsm.service.AllMasters;

/**
 * Admin CRUD service for Mail, SMS, Email Auth, Integrations (AD/Email/vROPS), Templates, and Outages.
 */
@Service
@Transactional
public class MobileAdminConfigService {

	private static final DateTimeFormatter OUTAGE_TS_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss");

	private final SessionFactory sessionFactory;
	private final AllMasters allMasters;

	public MobileAdminConfigService(SessionFactory sessionFactory, AllMasters allMasters) {
		this.sessionFactory = sessionFactory;
		this.allMasters = allMasters;
	}

	// ---- Mail Servers ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listMailServers(String company) {
		List<mail_config> rows = queryByCompany("mail_config", "COMPANY", "SNO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (mail_config mc : rows) {
			items.add(toMailServerMap(mc));
		}
		return items;
	}

	public Map<String, Object> createMailServer(Map<String, Object> body) {
		mail_config mc = new mail_config();
		mc.setSNO(nextId(currentSession(), "mail_config", "SNO"));
		mc.setCOMPANY(reqField(body, "company"));
		mc.setHOST(reqField(body, "host"));
		mc.setPORT(optInt(body, "port", 587));
		mc.setE_MAIL(reqField(body, "email"));
		mc.setPASSWRD(optField(body, "password", ""));
		mc.setAUTHO(optField(body, "authEnabled", "true"));
		mc.setSTART_TLS(optField(body, "startTls", "true"));
		mc.setSENDERID(optField(body, "senderId", mc.getE_MAIL()));
		mc.setALERT_TRIGGER_TIME(optField(body, "alertTriggerTime", ""));
		currentSession().save(mc);
		return toMailServerMap(mc);
	}

	public Map<String, Object> updateMailServer(int id, Map<String, Object> body) {
		mail_config mc = requireEntity(currentSession(), mail_config.class, id, "Mail config not found");
		if (hasField(body, "company")) mc.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "host")) mc.setHOST(reqField(body, "host"));
		if (hasField(body, "port")) mc.setPORT(optInt(body, "port", mc.getPORT()));
		if (hasField(body, "email")) mc.setE_MAIL(reqField(body, "email"));
		if (hasField(body, "password") && !trim(optField(body, "password", "")).isEmpty()) {
			mc.setPASSWRD(trim(optField(body, "password", "")));
		}
		if (hasField(body, "authEnabled")) mc.setAUTHO(optField(body, "authEnabled", "true"));
		if (hasField(body, "startTls")) mc.setSTART_TLS(optField(body, "startTls", "true"));
		if (hasField(body, "senderId")) mc.setSENDERID(optField(body, "senderId", ""));
		if (hasField(body, "alertTriggerTime")) mc.setALERT_TRIGGER_TIME(optField(body, "alertTriggerTime", ""));
		currentSession().update(mc);
		return toMailServerMap(mc);
	}

	public Map<String, Object> deleteMailServer(int id) {
		mail_config mc = requireEntity(currentSession(), mail_config.class, id, "Mail config not found");
		currentSession().delete(mc);
		return deletedId(id);
	}

	// ---- SMS Config ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listSmsConfigs(String company) {
		List<sms_config> rows = queryByCompany("sms_config", "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (sms_config sc : rows) {
			items.add(toSmsMap(sc));
		}
		return items;
	}

	public Map<String, Object> saveSmsConfig(Map<String, Object> body) {
		sms_config sc = new sms_config();
		sc.setSR_NO(nextId(currentSession(), "sms_config", "SR_NO"));
		sc.setCOMPANY(reqField(body, "company"));
		sc.setAPI_NAME(reqField(body, "apiName"));
		sc.setURL(reqField(body, "url"));
		sc.setPARAM(optField(body, "param", ""));
		sc.setACTIVE(optField(body, "active", "Active"));
		currentSession().save(sc);
		return toSmsMap(sc);
	}

	public Map<String, Object> deleteSmsConfig(int id) {
		sms_config sc = requireEntity(currentSession(), sms_config.class, id, "SMS config not found");
		currentSession().delete(sc);
		return deletedId(id);
	}

	// ---- Email Auth ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listEmailAuth() {
		List<mailconfigset> rows = currentSession().createQuery("FROM mailconfigset ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (mailconfigset m : rows) {
			items.add(toEmailAuthMap(m));
		}
		return items;
	}

	public Map<String, Object> createEmailAuth(Map<String, Object> body) {
		mailconfigset m = new mailconfigset();
		m.setSR_NO(nextId(currentSession(), "mailconfigset", "SR_NO"));
		m.setUSER_TYPE(reqField(body, "userType"));
		m.setUSER_NAME(reqField(body, "username"));
		m.setMAIL_AUTH(optField(body, "mailAuth", "ON"));
		currentSession().save(m);
		return toEmailAuthMap(m);
	}

	public Map<String, Object> updateEmailAuth(int id, Map<String, Object> body) {
		mailconfigset m = requireEntity(currentSession(), mailconfigset.class, id, "Email auth entry not found");
		if (hasField(body, "userType")) m.setUSER_TYPE(reqField(body, "userType"));
		if (hasField(body, "username")) m.setUSER_NAME(reqField(body, "username"));
		if (hasField(body, "mailAuth")) m.setMAIL_AUTH(optField(body, "mailAuth", "ON"));
		currentSession().update(m);
		return toEmailAuthMap(m);
	}

	public Map<String, Object> deleteEmailAuth(int id) {
		mailconfigset m = requireEntity(currentSession(), mailconfigset.class, id, "Email auth entry not found");
		currentSession().delete(m);
		return deletedId(id);
	}

	// ---- AD Integration ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listAdIntegrations(String company) {
		List<AD_INTEGRATION> rows = queryByCompany("AD_INTEGRATION", "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (AD_INTEGRATION ad : rows) {
			items.add(toAdIntegrationMap(ad));
		}
		return items;
	}

	public Map<String, Object> createAdIntegration(Map<String, Object> body) {
		AD_INTEGRATION ad = new AD_INTEGRATION();
		ad.setSR_NO(nextId(currentSession(), "AD_INTEGRATION", "SR_NO"));
		ad.setCOMPANY(reqField(body, "company"));
		ad.setHOST(reqField(body, "host"));
		ad.setPORT(optField(body, "port", "389"));
		ad.setDOMAIN_NAME(reqField(body, "domainName"));
		ad.setUSERNAME(reqField(body, "username"));
		ad.setPASSWORD(reqField(body, "password"));
		currentSession().save(ad);
		return toAdIntegrationMap(ad);
	}

	public Map<String, Object> updateAdIntegration(int id, Map<String, Object> body) {
		AD_INTEGRATION ad = requireEntity(currentSession(), AD_INTEGRATION.class, id, "AD integration not found");
		if (hasField(body, "company")) ad.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "host")) ad.setHOST(reqField(body, "host"));
		if (hasField(body, "port")) ad.setPORT(optField(body, "port", "389"));
		if (hasField(body, "domainName")) ad.setDOMAIN_NAME(reqField(body, "domainName"));
		if (hasField(body, "username")) ad.setUSERNAME(reqField(body, "username"));
		if (hasField(body, "password") && !trim(optField(body, "password", "")).isEmpty()) {
			ad.setPASSWORD(trim(optField(body, "password", "")));
		}
		currentSession().update(ad);
		return toAdIntegrationMap(ad);
	}

	public Map<String, Object> testAdIntegration(Map<String, Object> body) {
		String result = allMasters.testadIntegration(
				reqField(body, "username"),
				reqField(body, "password"),
				reqField(body, "host"),
				reqField(body, "domainName"),
				optField(body, "port", "389"));
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("testResult", nonEmptyOr(result, "fail"));
		return data;
	}

	public Map<String, Object> deleteAdIntegration(int id) {
		AD_INTEGRATION ad = requireEntity(currentSession(), AD_INTEGRATION.class, id, "AD integration not found");
		currentSession().delete(ad);
		return deletedId(id);
	}

	// ---- Email Listener Integration ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listEmailListeners(String company) {
		List<EMAIL_LISTENER> rows = queryByCompany("EMAIL_LISTENER", "COMPANY_NAME", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (EMAIL_LISTENER el : rows) {
			items.add(toEmailListenerMap(el));
		}
		return items;
	}

	public Map<String, Object> createEmailListener(Map<String, Object> body) {
		EMAIL_LISTENER el = new EMAIL_LISTENER();
		el.setSR_NO(nextId(currentSession(), "EMAIL_LISTENER", "SR_NO"));
		el.setCOMPANY_NAME(reqField(body, "company"));
		el.setMAIL_SERVER(reqField(body, "mailServer"));
		el.setPORT(optField(body, "port", "993"));
		el.setEMAIL_FOLDER(optField(body, "emailFolder", "INBOX"));
		el.setSUBJECT_RESTRICTION(optField(body, "subjectRestriction", ""));
		el.setUSERNAME(reqField(body, "username"));
		el.setPASSWORD(reqField(body, "password"));
		currentSession().save(el);
		return toEmailListenerMap(el);
	}

	public Map<String, Object> updateEmailListener(int id, Map<String, Object> body) {
		EMAIL_LISTENER el = requireEntity(currentSession(), EMAIL_LISTENER.class, id, "Email integration not found");
		if (hasField(body, "company")) el.setCOMPANY_NAME(reqField(body, "company"));
		if (hasField(body, "mailServer")) el.setMAIL_SERVER(reqField(body, "mailServer"));
		if (hasField(body, "port")) el.setPORT(optField(body, "port", "993"));
		if (hasField(body, "emailFolder")) el.setEMAIL_FOLDER(optField(body, "emailFolder", "INBOX"));
		if (hasField(body, "subjectRestriction")) el.setSUBJECT_RESTRICTION(optField(body, "subjectRestriction", ""));
		if (hasField(body, "username")) el.setUSERNAME(reqField(body, "username"));
		if (hasField(body, "password") && !trim(optField(body, "password", "")).isEmpty()) {
			el.setPASSWORD(trim(optField(body, "password", "")));
		}
		currentSession().update(el);
		return toEmailListenerMap(el);
	}

	public Map<String, Object> deleteEmailListener(int id) {
		EMAIL_LISTENER el = requireEntity(currentSession(), EMAIL_LISTENER.class, id, "Email integration not found");
		currentSession().delete(el);
		return deletedId(id);
	}

	// ---- vROPS Integration ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listVropsIntegrations() {
		List<VROPS_INTEGRATION> rows = currentSession()
				.createQuery("FROM VROPS_INTEGRATION ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (VROPS_INTEGRATION v : rows) {
			items.add(toVropsMap(v));
		}
		return items;
	}

	public Map<String, Object> createVropsIntegration(Map<String, Object> body) {
		VROPS_INTEGRATION v = new VROPS_INTEGRATION();
		v.setSR_NO(nextId(currentSession(), "VROPS_INTEGRATION", "SR_NO"));
		v.setALERT_TYPE(reqField(body, "alertType"));
		v.setSERVICE_URL(reqField(body, "serviceUrl"));
		v.setUSERNAME(reqField(body, "username"));
		v.setPASSWORD(reqField(body, "password"));
		v.setVERIFY_CERTIFICATE(optField(body, "verifyCertificate", "true"));
		v.setIGNORE_HOSTNAME(optField(body, "ignoreHostname", "false"));
		currentSession().save(v);
		return toVropsMap(v);
	}

	public Map<String, Object> deleteVropsIntegration(int id) {
		VROPS_INTEGRATION v = requireEntity(currentSession(), VROPS_INTEGRATION.class, id,
				"vROPS integration not found");
		currentSession().delete(v);
		return deletedId(id);
	}

	// ---- Mail Templates & E-Form Mail Templates ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listMailTemplates(boolean eform, String company) {
		String entity = eform ? "EFORM_MAIL_TEMPLATE" : "ADD_MAIL_TEMPLATE";
		List<?> rows = queryByCompany(entity, "COMPANY", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (Object row : rows) {
			if (eform) {
				EFORM_MAIL_TEMPLATE t = (EFORM_MAIL_TEMPLATE) row;
				items.add(mailTemplateMap(t.getSR_NO(), t.getCOMPANY(), t.getSTATUS(), t.getSUBJECT(),
						t.getMAILBODY(), t.getEMAIL_TRIGGER(), t.getTICKET_TYPE(), t.getMAIL_FOOTER()));
			} else {
				ADD_MAIL_TEMPLATE t = (ADD_MAIL_TEMPLATE) row;
				items.add(mailTemplateMap(t.getSR_NO(), t.getCOMPANY(), t.getSTATUS(), t.getSUBJECT(),
						t.getMAILBODY(), t.getEMAIL_TRIGGER(), t.getTICKET_TYPE(), t.getMAIL_FOOTER()));
			}
		}
		return items;
	}

	public Map<String, Object> createMailTemplate(boolean eform, Map<String, Object> body) {
		String company = reqField(body, "company");
		String status = reqField(body, "status");
		String subject = reqField(body, "subject");
		String mailBody = reqField(body, "mailBody");
		String emailTrigger = optField(body, "emailTrigger", "ON");
		String ticketType = optField(body, "ticketType", "Incident");
		String footer = optField(body, "mailFooter", "");

		if (eform) {
			EFORM_MAIL_TEMPLATE t = new EFORM_MAIL_TEMPLATE();
			t.setSR_NO(nextId(currentSession(), "EFORM_MAIL_TEMPLATE", "SR_NO"));
			t.setCOMPANY(company);
			t.setSTATUS(status);
			t.setSUBJECT(subject);
			t.setMAILBODY(mailBody);
			t.setEMAIL_TRIGGER(emailTrigger);
			t.setTICKET_TYPE(ticketType);
			t.setMAIL_FOOTER(footer);
			currentSession().save(t);
			return mailTemplateMap(t.getSR_NO(), company, status, subject, mailBody, emailTrigger, ticketType, footer);
		}
		ADD_MAIL_TEMPLATE t = new ADD_MAIL_TEMPLATE();
		t.setSR_NO(nextId(currentSession(), "ADD_MAIL_TEMPLATE", "SR_NO"));
		t.setCOMPANY(company);
		t.setSTATUS(status);
		t.setSUBJECT(subject);
		t.setMAILBODY(mailBody);
		t.setEMAIL_TRIGGER(emailTrigger);
		t.setTICKET_TYPE(ticketType);
		t.setMAIL_FOOTER(footer);
		currentSession().save(t);
		return mailTemplateMap(t.getSR_NO(), company, status, subject, mailBody, emailTrigger, ticketType, footer);
	}

	public Map<String, Object> updateMailTemplate(boolean eform, int id, Map<String, Object> body) {
		if (eform) {
			EFORM_MAIL_TEMPLATE t = requireEntity(currentSession(), EFORM_MAIL_TEMPLATE.class, id,
					"E-Form mail template not found");
			if (hasField(body, "company")) t.setCOMPANY(reqField(body, "company"));
			if (hasField(body, "status")) t.setSTATUS(reqField(body, "status"));
			if (hasField(body, "subject")) t.setSUBJECT(reqField(body, "subject"));
			if (hasField(body, "mailBody")) t.setMAILBODY(reqField(body, "mailBody"));
			if (hasField(body, "emailTrigger")) t.setEMAIL_TRIGGER(optField(body, "emailTrigger", "ON"));
			if (hasField(body, "ticketType")) t.setTICKET_TYPE(optField(body, "ticketType", "Incident"));
			if (hasField(body, "mailFooter")) t.setMAIL_FOOTER(optField(body, "mailFooter", ""));
			currentSession().update(t);
			return mailTemplateMap(t.getSR_NO(), t.getCOMPANY(), t.getSTATUS(), t.getSUBJECT(),
					t.getMAILBODY(), t.getEMAIL_TRIGGER(), t.getTICKET_TYPE(), t.getMAIL_FOOTER());
		}
		ADD_MAIL_TEMPLATE t = requireEntity(currentSession(), ADD_MAIL_TEMPLATE.class, id,
				"Mail template not found");
		if (hasField(body, "company")) t.setCOMPANY(reqField(body, "company"));
		if (hasField(body, "status")) t.setSTATUS(reqField(body, "status"));
		if (hasField(body, "subject")) t.setSUBJECT(reqField(body, "subject"));
		if (hasField(body, "mailBody")) t.setMAILBODY(reqField(body, "mailBody"));
		if (hasField(body, "emailTrigger")) t.setEMAIL_TRIGGER(optField(body, "emailTrigger", "ON"));
		if (hasField(body, "ticketType")) t.setTICKET_TYPE(optField(body, "ticketType", "Incident"));
		if (hasField(body, "mailFooter")) t.setMAIL_FOOTER(optField(body, "mailFooter", ""));
		currentSession().update(t);
		return mailTemplateMap(t.getSR_NO(), t.getCOMPANY(), t.getSTATUS(), t.getSUBJECT(),
				t.getMAILBODY(), t.getEMAIL_TRIGGER(), t.getTICKET_TYPE(), t.getMAIL_FOOTER());
	}

	public Map<String, Object> deleteMailTemplate(boolean eform, int id) {
		if (eform) {
			EFORM_MAIL_TEMPLATE t = requireEntity(currentSession(), EFORM_MAIL_TEMPLATE.class, id,
					"E-Form mail template not found");
			currentSession().delete(t);
		} else {
			ADD_MAIL_TEMPLATE t = requireEntity(currentSession(), ADD_MAIL_TEMPLATE.class, id,
					"Mail template not found");
			currentSession().delete(t);
		}
		return deletedId(id);
	}

	// ---- General, Priority, and Category Templates ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listTemplates(boolean priorityTemplate) {
		String entity = priorityTemplate ? "prioritytemplatemaster" : "templatemaster";
		List<?> rows = currentSession().createQuery("FROM " + entity + " ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (Object row : rows) {
			if (priorityTemplate) {
				prioritytemplatemaster pt = (prioritytemplatemaster) row;
				items.add(simpleTemplateMap(pt.getSR_NO(), pt.getNAME(), pt.getATTRIBUTES()));
			} else {
				templatemaster tm = (templatemaster) row;
				items.add(simpleTemplateMap(tm.getSR_NO(), tm.getNAME(), tm.getATTRIBUTES()));
			}
		}
		return items;
	}

	public Map<String, Object> createTemplate(boolean priorityTemplate, Map<String, Object> body) {
		String name = reqField(body, "name");
		String attributes = reqField(body, "attributes");
		if (priorityTemplate) {
			prioritytemplatemaster pt = new prioritytemplatemaster();
			pt.setSR_NO(nextId(currentSession(), "prioritytemplatemaster", "SR_NO"));
			pt.setNAME(name);
			pt.setATTRIBUTES(attributes);
			currentSession().save(pt);
			return simpleTemplateMap(pt.getSR_NO(), name, attributes);
		}
		templatemaster tm = new templatemaster();
		tm.setSR_NO(nextId(currentSession(), "templatemaster", "SR_NO"));
		tm.setNAME(name);
		tm.setATTRIBUTES(attributes);
		currentSession().save(tm);
		return simpleTemplateMap(tm.getSR_NO(), name, attributes);
	}

	public Map<String, Object> deleteTemplate(boolean priorityTemplate, int id) {
		if (priorityTemplate) {
			prioritytemplatemaster pt = requireEntity(currentSession(), prioritytemplatemaster.class, id,
					"Priority template not found");
			currentSession().delete(pt);
		} else {
			templatemaster tm = requireEntity(currentSession(), templatemaster.class, id,
					"Template not found");
			currentSession().delete(tm);
		}
		return deletedId(id);
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listCategoryTemplates() {
		List<category_template_master> rows = currentSession()
				.createQuery("FROM category_template_master ORDER BY SR_NO DESC").list();
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (category_template_master ct : rows) {
			items.add(toCategoryTemplateMap(ct));
		}
		return items;
	}

	public Map<String, Object> createCategoryTemplate(Map<String, Object> body) {
		category_template_master ct = new category_template_master();
		ct.setSR_NO(nextId(currentSession(), "category_template_master", "SR_NO"));
		ct.setCATEGORY(reqField(body, "category"));
		ct.setSUB_CATEGORY1(optField(body, "subCategory1", "NA"));
		ct.setSUB_CATEGORY2(optField(body, "subCategory2", "NA"));
		ct.setPRIORITY(optField(body, "priority", "Medium"));
		ct.setSEVERITY(optField(body, "severity", "Medium"));
		currentSession().save(ct);
		return toCategoryTemplateMap(ct);
	}

	public Map<String, Object> deleteCategoryTemplate(int id) {
		category_template_master ct = requireEntity(currentSession(), category_template_master.class, id,
				"Category template not found");
		currentSession().delete(ct);
		return deletedId(id);
	}

	// ---- Outages ----

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listOutages(String company) {
		List<outage_master> rows = queryByCompany("outage_master", "COMPANY_NAME", "SR_NO", company);
		List<Map<String, Object>> items = new ArrayList<>(rows.size());
		for (outage_master om : rows) {
			items.add(toOutageMap(om));
		}
		return items;
	}

	public Map<String, Object> createOutage(Map<String, Object> body, MobileUserClaims user) {
		outage_master om = new outage_master();
		om.setSR_NO(nextId(currentSession(), "outage_master", "SR_NO"));
		om.setCOMPANY_NAME(reqField(body, "company"));
		om.setBRANCH_NAME(optField(body, "branch", "All"));
		om.setDEPARTMENT_NAME(optField(body, "department", "All"));
		om.setSEVERITY(optField(body, "severity", "High"));
		om.setMESSAGE(reqField(body, "message"));
		om.setVISIBILITY(optField(body, "visibility", "All"));
		om.setUSERNAME(user.getUsername());
		om.setUSERROLE(user.getRole());
		om.setMSG_DATETIME(LocalDateTime.now().format(OUTAGE_TS_FORMAT));
		om.setDAYS(optInt(body, "days", 0));
		om.setHOURS(optInt(body, "hours", 1));
		om.setMINUTES(optInt(body, "minutes", 0));
		om.setSECONDS(optInt(body, "seconds", 0));
		currentSession().save(om);
		return toOutageMap(om);
	}

	public Map<String, Object> deleteOutage(int id) {
		outage_master om = requireEntity(currentSession(), outage_master.class, id, "Outage notice not found");
		currentSession().delete(om);
		return deletedId(id);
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

	private static Map<String, Object> toMailServerMap(mail_config mc) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", mc.getSNO());
		map.put("company", nonEmptyOr(mc.getCOMPANY(), ""));
		map.put("host", nonEmptyOr(mc.getHOST(), ""));
		map.put("port", mc.getPORT());
		map.put("email", nonEmptyOr(mc.getE_MAIL(), ""));
		map.put("passwordConfigured", !trim(mc.getPASSWRD()).isEmpty());
		map.put("authEnabled", nonEmptyOr(mc.getAUTHO(), ""));
		map.put("startTls", nonEmptyOr(mc.getSTART_TLS(), ""));
		map.put("senderId", nonEmptyOr(mc.getSENDERID(), ""));
		map.put("alertTriggerTime", nonEmptyOr(mc.getALERT_TRIGGER_TIME(), ""));
		return map;
	}

	private static Map<String, Object> toSmsMap(sms_config sc) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", sc.getSR_NO());
		map.put("company", nonEmptyOr(sc.getCOMPANY(), ""));
		map.put("apiName", nonEmptyOr(sc.getAPI_NAME(), ""));
		map.put("url", nonEmptyOr(sc.getURL(), ""));
		map.put("param", nonEmptyOr(sc.getPARAM(), ""));
		map.put("active", nonEmptyOr(sc.getACTIVE(), ""));
		return map;
	}

	private static Map<String, Object> toEmailAuthMap(mailconfigset m) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", m.getSR_NO());
		map.put("userType", nonEmptyOr(m.getUSER_TYPE(), ""));
		map.put("username", nonEmptyOr(m.getUSER_NAME(), ""));
		map.put("mailAuth", nonEmptyOr(m.getMAIL_AUTH(), ""));
		return map;
	}

	private static Map<String, Object> toAdIntegrationMap(AD_INTEGRATION ad) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", ad.getSR_NO());
		map.put("company", nonEmptyOr(ad.getCOMPANY(), ""));
		map.put("host", nonEmptyOr(ad.getHOST(), ""));
		map.put("port", nonEmptyOr(ad.getPORT(), ""));
		map.put("domainName", nonEmptyOr(ad.getDOMAIN_NAME(), ""));
		map.put("username", nonEmptyOr(ad.getUSERNAME(), ""));
		map.put("passwordConfigured", !trim(ad.getPASSWORD()).isEmpty());
		return map;
	}

	private static Map<String, Object> toEmailListenerMap(EMAIL_LISTENER el) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", el.getSR_NO());
		map.put("company", nonEmptyOr(el.getCOMPANY_NAME(), ""));
		map.put("mailServer", nonEmptyOr(el.getMAIL_SERVER(), ""));
		map.put("port", nonEmptyOr(el.getPORT(), ""));
		map.put("emailFolder", nonEmptyOr(el.getEMAIL_FOLDER(), ""));
		map.put("subjectRestriction", nonEmptyOr(el.getSUBJECT_RESTRICTION(), ""));
		map.put("username", nonEmptyOr(el.getUSERNAME(), ""));
		map.put("passwordConfigured", !trim(el.getPASSWORD()).isEmpty());
		return map;
	}

	private static Map<String, Object> toVropsMap(VROPS_INTEGRATION v) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", v.getSR_NO());
		map.put("alertType", nonEmptyOr(v.getALERT_TYPE(), ""));
		map.put("serviceUrl", nonEmptyOr(v.getSERVICE_URL(), ""));
		map.put("username", nonEmptyOr(v.getUSERNAME(), ""));
		map.put("passwordConfigured", !trim(v.getPASSWORD()).isEmpty());
		map.put("verifyCertificate", nonEmptyOr(v.getVERIFY_CERTIFICATE(), ""));
		map.put("ignoreHostname", nonEmptyOr(v.getIGNORE_HOSTNAME(), ""));
		return map;
	}

	private static Map<String, Object> mailTemplateMap(int id, String company, String status,
			String subject, String mailBody, String emailTrigger, String ticketType, String footer) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", id);
		map.put("company", nonEmptyOr(company, ""));
		map.put("status", nonEmptyOr(status, ""));
		map.put("subject", nonEmptyOr(subject, ""));
		map.put("mailBody", nonEmptyOr(mailBody, ""));
		map.put("emailTrigger", nonEmptyOr(emailTrigger, ""));
		map.put("ticketType", nonEmptyOr(ticketType, ""));
		map.put("mailFooter", nonEmptyOr(footer, ""));
		return map;
	}

	private static Map<String, Object> simpleTemplateMap(int id, String name, String attributes) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", id);
		map.put("name", nonEmptyOr(name, ""));
		map.put("attributes", nonEmptyOr(attributes, ""));
		return map;
	}

	private static Map<String, Object> toCategoryTemplateMap(category_template_master ct) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", ct.getSR_NO());
		map.put("category", nonEmptyOr(ct.getCATEGORY(), ""));
		map.put("subCategory1", nonEmptyOr(ct.getSUB_CATEGORY1(), "NA"));
		map.put("subCategory2", nonEmptyOr(ct.getSUB_CATEGORY2(), "NA"));
		map.put("priority", nonEmptyOr(ct.getPRIORITY(), "Medium"));
		map.put("severity", nonEmptyOr(ct.getSEVERITY(), "Medium"));
		return map;
	}

	private static Map<String, Object> toOutageMap(outage_master om) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", om.getSR_NO());
		map.put("company", nonEmptyOr(om.getCOMPANY_NAME(), ""));
		map.put("branch", nonEmptyOr(om.getBRANCH_NAME(), ""));
		map.put("department", nonEmptyOr(om.getDEPARTMENT_NAME(), ""));
		map.put("severity", nonEmptyOr(om.getSEVERITY(), ""));
		map.put("message", nonEmptyOr(om.getMESSAGE(), ""));
		map.put("visibility", nonEmptyOr(om.getVISIBILITY(), ""));
		map.put("postedBy", nonEmptyOr(om.getUSERNAME(), ""));
		map.put("postedAt", nonEmptyOr(om.getMSG_DATETIME(), ""));
		map.put("days", om.getDAYS());
		map.put("hours", om.getHOURS());
		map.put("minutes", om.getMINUTES());
		map.put("seconds", om.getSECONDS());
		return map;
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}
}
