package com.velox.itsm.api;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.hibernate.LockMode;
import org.hibernate.Query;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.velox.itsm.model.DaywiseTask;
import com.velox.itsm.model.MobileDeviceToken;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.MobileTaskApiState;
import com.velox.itsm.model.ReviseDateHistory;
import com.velox.itsm.model.TaskOverdueDelivery;
import com.velox.itsm.model.loginmaster;
import com.velox.itsm.model.mail_config;

/** REST support for registered mobile devices and durable overdue in-app events. */
@Service
@Transactional
public class MobileOverdueNotificationService {

	private final SessionFactory sessionFactory;
	private final boolean enabled;
	private final MobileTaskCompletionService completions;
	@Value("${pms.notifications.push.enabled:false}")
	private boolean pushEnabled;

	public MobileOverdueNotificationService(SessionFactory sessionFactory, boolean enabled) {
		this(sessionFactory, enabled, null);
	}

	@Autowired
	public MobileOverdueNotificationService(SessionFactory sessionFactory,
			@Value("${pms.notifications.overdue.enabled:false}") boolean enabled,
			MobileTaskCompletionService completions) {
		this.sessionFactory = sessionFactory;
		this.enabled = enabled;
		this.completions = completions;
	}

	public Map<String, Object> registerDevice(MobileUserClaims actor, MobileDeviceTokenRequest request) {
		if (request == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Device payload is required");
		}
		String token = trim(request.getToken());
		String platform = trim(request.getPlatform()).toUpperCase(Locale.ROOT);
		if (token.isEmpty() || token.length() > 2000) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_token", "A valid device token is required");
		}
		if (!Arrays.asList("IOS", "ANDROID", "WEB").contains(platform)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_platform", "platform must be IOS, ANDROID, or WEB");
		}
		loginmaster account = resolveAccount(actor);
		String hash = sha256(token);
		Session session = currentSession();
		@SuppressWarnings("unchecked")
		List<MobileDeviceToken> rows = session.createQuery("FROM MobileDeviceToken WHERE TOKEN_HASH = :hash")
				.setParameter("hash", hash).list();
		LocalDateTime now = LocalDateTime.now(java.time.ZoneOffset.UTC);
		MobileDeviceToken row = rows.isEmpty() ? new MobileDeviceToken() : rows.get(0);
		row.setCompany(account.getCOMPANY());
		row.setLoginId(account.getLOGINID());
		row.setTokenHash(hash);
		row.setDeviceToken(token);
		row.setPlatform(platform);
		row.setActiveStatus("True");
		row.setUpdatedAt(now);
		if (row.getSrNo() == 0L) {
			row.setCreatedAt(now);
			session.save(row);
		}
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("registered", true);
		data.put("platform", platform);
		return data;
	}

	public Map<String, Object> unregisterDevice(MobileUserClaims actor, MobileDeviceTokenRequest request) {
		if (request == null || trim(request.getToken()).isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_token", "A device token is required");
		}
		loginmaster account = resolveAccount(actor);
		String hash = sha256(trim(request.getToken()));
		Query update = currentSession().createQuery(
				"UPDATE MobileDeviceToken SET ACTIVE_STATUS = 'False', UPDATED_AT = :now "
				+ "WHERE TOKEN_HASH = :hash AND LOGINID = :loginId AND COMPANY = :company");
		update.setParameter("now", LocalDateTime.now(ZoneOffset.UTC));
		update.setParameter("hash", hash);
		update.setParameter("loginId", account.getLOGINID());
		update.setParameter("company", account.getCOMPANY());
		int removed = update.executeUpdate();
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("removed", removed > 0);
		return data;
	}

	/** Runs only after an operator explicitly enables overdue reminders in configuration. */
	@Scheduled(fixedDelayString = "${pms.notifications.overdue.scan-ms:60000}")
	public void scanOverdueTasks() {
		scanOverdueTasks(LocalDateTime.now(ZoneOffset.UTC));
	}

	void scanOverdueTasks(LocalDateTime now) {
		if (!enabled) {
			return;
		}
		LocalDateTime effectiveNow = now == null ? LocalDateTime.now(ZoneOffset.UTC) : now;
		int afterId = 0;
		List<DaywiseTask> tasks;
		do {
			tasks = currentSession().createQuery(
					"FROM DaywiseTask WHERE SR_NO > :afterId AND END_DATE LIKE '____-__-__T%' "
					+ "AND (STATUS IS NULL OR LOWER(STATUS) NOT IN ('completed', 'cancelled', 'canceled')) "
					+ "ORDER BY SR_NO ASC", DaywiseTask.class)
					.setParameter("afterId", afterId).setMaxResults(500).list();
			for (DaywiseTask task : tasks) {
				afterId = task.getSR_NO();
				LocalDateTime due = parseDeadline(task.getEND_DATE());
				if (due != null && due.isBefore(effectiveNow)) dispatchOverdueTask(task, effectiveNow);
			}
		} while (tasks.size() == 500);
	}

	private void dispatchOverdueTask(DaywiseTask task, LocalDateTime now) {
		currentSession().refresh(task, LockMode.PESSIMISTIC_WRITE);
		LocalDateTime due = parseDeadline(task.getEND_DATE());
		if (due == null || !due.isBefore(now)
				|| Arrays.asList("completed", "cancelled", "canceled").contains(trim(task.getSTATUS()).toLowerCase(Locale.ROOT))) {
			return;
		}
		MobileTaskApiState assignment = currentSession().get(MobileTaskApiState.class,
				task.getSR_NO(), LockMode.PESSIMISTIC_READ);
		MobileProjectApiState project = task.getPROJECT_ID() == null ? null
				: currentSession().get(MobileProjectApiState.class, task.getPROJECT_ID());
		if (assignment == null && project == null) return;
		String company = assignment == null ? project.getCompany() : assignment.getCompany();
		if (project != null && !company.equalsIgnoreCase(project.getCompany())) return;
		loginmaster assignee = assignment == null ? null : activeEmployee(assignment.getAssigneeLoginId(), company);
		String deadlineKey = effectiveDeadlineKey(task, due);
		long overdueHours = java.time.Duration.between(due, now).toHours();
		createInAppEvent(task, due, deadlineKey, company, "ASSIGNEE", assignee, now);
		if (overdueHours >= 24) {
			createInAppEvent(task, due, deadlineKey, company, "TEAM_LEAD",
					project == null ? null : activeEmployee(project.getTeamLeadLoginId(), company), now);
		}
		if (overdueHours >= 48) {
			createInAppEvent(task, due, deadlineKey, company, "PROJECT_MANAGER",
					project == null ? null : activeEmployee(project.getProjectManagerLoginId(), company), now);
		}
		if (overdueHours >= 72) {
			createInAppEvent(task, due, deadlineKey, company, "MD", resolveUniqueRole("MD", company), now);
		}
		if (completions != null && overdueHours >= 24) {
			currentSession().flush();
			completions.markAdminEscalated(task.getSR_NO(), now.atOffset(ZoneOffset.UTC).toString());
		}
	}

	private String effectiveDeadlineKey(DaywiseTask task, LocalDateTime due) {
		List<ReviseDateHistory> history = currentSession().createQuery(
				"FROM ReviseDateHistory WHERE TASK_ID = :reference ORDER BY SR_NO DESC", ReviseDateHistory.class)
				.setParameter("reference", trim(task.getTask_ID())).setMaxResults(1).list();
		if (!history.isEmpty() && due.equals(parseDeadline(history.get(0).getREVISE_END_DATE()))) {
			return sha256(due + "|" + history.get(0).getSR_NO());
		}
		return sha256(due.toString());
	}

	private loginmaster activeEmployee(Integer employeeId, String company) {
		if (employeeId == null) return null;
		loginmaster employee = currentSession().get(loginmaster.class, employeeId);
		return employee != null && company.equalsIgnoreCase(employee.getCOMPANY())
				&& MobileReportingLine.isActive(employee) ? employee : null;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> listInAppEvents(MobileUserClaims actor, int requestedLimit) {
		loginmaster account = resolveAccount(actor);
		int limit = Math.max(1, Math.min(requestedLimit, 50));
		List<TaskOverdueDelivery> rows = currentSession().createQuery(
				"FROM TaskOverdueDelivery WHERE COMPANY = :company AND RECIPIENT_LOGINID = :loginId "
				+ "AND CHANNEL = 'IN_APP' AND DELIVERY_STATUS = 'DELIVERED' ORDER BY CREATED_AT DESC")
				.setParameter("company", account.getCOMPANY())
				.setParameter("loginId", account.getLOGINID())
				.setMaxResults(limit).list();
		List<Map<String, Object>> result = new ArrayList<>();
		for (TaskOverdueDelivery row : rows) {
			Map<String, Object> item = new LinkedHashMap<>();
			String stage = trim(row.getStage());
			String createdAtIso = row.getCreatedAt() == null ? ""
					: row.getCreatedAt().atOffset(ZoneOffset.UTC).toString();
			item.put("id", row.getEventKey());
			item.put("eventId", row.getEventKey());
			item.put("type", "ASSIGNEE".equals(stage) ? "TASK_OVERDUE" : "TASK_OVERDUE_ESCALATION");
			item.put("stage", stage);
			item.put("taskId", row.getTaskSrNo());
			item.put("taskKey", row.getTaskKey());
			item.put("title", "Overdue task: " + row.getTaskKey());
			item.put("message", row.getMessage());
			item.put("createdAt", createdAtIso);
			item.put("timestamp", createdAtIso);
			item.put("link", "/api/mobile/tasks/" + row.getTaskSrNo());
			result.add(item);
		}
		return result;
	}

	private void createInAppEvent(DaywiseTask task, LocalDateTime due, String deadlineKey, String company,
			String stage, loginmaster recipient, LocalDateTime now) {
		if (recipient == null) {
			recordUnresolvedStage(task, due, deadlineKey, company, stage, now);
			return;
		}
		String recipientKey = Integer.toString(recipient.getLOGINID());
		String taskKey = trim(task.getTask_ID());
		if (taskKey.isEmpty()) {
			taskKey = "TASK-" + task.getSR_NO();
		}
		String eventKey = sha256(company + "|" + task.getSR_NO() + "|" + deadlineKey + "|" + stage
				+ "|" + recipientKey + "|IN_APP");
		Query existing = currentSession().createQuery(
				"SELECT COUNT(*) FROM TaskOverdueDelivery WHERE EVENT_KEY = :eventKey");
		existing.setParameter("eventKey", eventKey);
		if (((Number) existing.uniqueResult()).longValue() > 0) {
			afterStageEventRecorded(task, due, company, stage, recipient, taskKey, deadlineKey, now);
			return;
		}
		TaskOverdueDelivery event = new TaskOverdueDelivery();
		event.setEventKey(eventKey);
		event.setCompany(company);
		event.setTaskSrNo(task.getSR_NO());
		event.setTaskKey(taskKey);
		event.setDueAt(due);
		event.setDeadlineKey(deadlineKey);
		event.setStage(stage);
		event.setRecipientKey(recipientKey);
		event.setRecipientLoginId(recipient.getLOGINID());
		event.setRecipientName(trim(recipient.getFULL_NAME()));
		event.setRecipientEmail(trim(recipient.getEMAIL()));
		event.setChannel("IN_APP");
		event.setDeliveryStatus("DELIVERED");
		event.setMessage("Task " + taskKey + " passed its deadline " + due + ".");
		event.setAttempts(0);
		event.setCreatedAt(now);
		event.setUpdatedAt(now);
		currentSession().save(event);
		afterStageEventRecorded(task, due, company, stage, recipient, taskKey, deadlineKey, now);
		if (pushEnabled) enqueuePush(task, due, company, stage, recipient, taskKey, deadlineKey, now);
	}

	private void afterStageEventRecorded(DaywiseTask task, LocalDateTime due, String company, String stage,
			loginmaster recipient, String taskKey, String deadlineKey, LocalDateTime now) {
		if ("ASSIGNEE".equals(stage)) {
			deliverAssigneeEmail(task, due, company, recipient, taskKey, deadlineKey, now);
		} else if (completions != null && ("MD".equals(stage) || "ADMIN".equals(stage))) {
			currentSession().flush();
			completions.markAdminEscalated(task.getSR_NO(), now.atOffset(ZoneOffset.UTC).toString());
		}
	}

	private void recordUnresolvedStage(DaywiseTask task, LocalDateTime due, String deadlineKey, String company,
			String stage, LocalDateTime now) {
		String eventKey = sha256(company + "|" + task.getSR_NO() + "|" + deadlineKey
				+ "|" + stage + "|UNRESOLVED|IN_APP");
		Number count = (Number) currentSession().createQuery(
				"SELECT COUNT(*) FROM TaskOverdueDelivery WHERE EVENT_KEY = :key")
				.setParameter("key", eventKey).uniqueResult();
		if (count != null && count.longValue() > 0L) return;
		String taskKey = trim(task.getTask_ID()).isEmpty() ? "TASK-" + task.getSR_NO() : trim(task.getTask_ID());
		TaskOverdueDelivery event = new TaskOverdueDelivery();
		event.setEventKey(eventKey);
		event.setCompany(company);
		event.setTaskSrNo(task.getSR_NO());
		event.setTaskKey(taskKey);
		event.setDueAt(due);
		event.setDeadlineKey(deadlineKey);
		event.setStage(stage);
		event.setRecipientKey("UNRESOLVED:" + stage);
		event.setChannel("IN_APP");
		event.setDeliveryStatus("UNRESOLVED");
		event.setMessage("No unique recipient could be resolved for this overdue stage.");
		event.setAttempts(0);
		event.setCreatedAt(now);
		event.setUpdatedAt(now);
		currentSession().save(event);
	}

	private void enqueuePush(DaywiseTask task, LocalDateTime due, String company, String stage,
			loginmaster recipient, String taskKey, String deadlineKey, LocalDateTime now) {
		@SuppressWarnings("unchecked")
		List<MobileDeviceToken> devices = currentSession().createQuery(
				"FROM MobileDeviceToken WHERE company = :company AND loginId = :loginId "
				+ "AND activeStatus = 'True' AND platform IN ('IOS', 'ANDROID')", MobileDeviceToken.class)
				.setParameter("company", company).setParameter("loginId", recipient.getLOGINID()).list();
		for (MobileDeviceToken device : devices) {
			if (!MobileExpoPushClient.isExpoToken(device.getDeviceToken())) continue;
			String eventKey = sha256(company + "|" + task.getSR_NO() + "|" + deadlineKey
					+ "|" + stage + "|" + recipient.getLOGINID() + ":" + device.getTokenHash() + "|PUSH");
			Number count = (Number) currentSession().createQuery(
					"SELECT COUNT(*) FROM TaskOverdueDelivery WHERE EVENT_KEY = :key")
					.setParameter("key", eventKey).uniqueResult();
			if (count != null && count.longValue() > 0L) continue;
			TaskOverdueDelivery delivery = new TaskOverdueDelivery();
			delivery.setEventKey(eventKey);
			delivery.setCompany(company);
			delivery.setTaskSrNo(task.getSR_NO());
			delivery.setTaskKey(taskKey);
			delivery.setDueAt(due);
			delivery.setDeadlineKey(deadlineKey);
			delivery.setStage(stage);
			delivery.setRecipientKey(recipient.getLOGINID() + ":" + device.getTokenHash());
			delivery.setRecipientLoginId(recipient.getLOGINID());
			delivery.setRecipientName(trim(recipient.getFULL_NAME()));
			delivery.setChannel("PUSH");
			delivery.setDeliveryStatus("QUEUED");
			delivery.setMessage("Open PMS to view your task alerts.");
			delivery.setRetryAt(now);
			delivery.setAttempts(0);
			delivery.setCreatedAt(now);
			delivery.setUpdatedAt(now);
			currentSession().save(delivery);
		}
	}

	boolean isCurrentPushRecipient(TaskOverdueDelivery delivery, LocalDateTime now) {
		Session session = currentSession();
		DaywiseTask task = session.get(DaywiseTask.class, delivery.getTaskSrNo());
		if (task == null || Arrays.asList("completed", "cancelled", "canceled")
				.contains(trim(task.getSTATUS()).toLowerCase(Locale.ROOT))) return false;
		LocalDateTime due = parseDeadline(task.getEND_DATE());
		if (!delivery.getDueAt().equals(due) || !due.isBefore(now)
				|| !delivery.getDeadlineKey().equals(effectiveDeadlineKey(task, due))) return false;
		MobileTaskApiState assignment = session.get(MobileTaskApiState.class, task.getSR_NO());
		MobileProjectApiState project = task.getPROJECT_ID() == null ? null
				: session.get(MobileProjectApiState.class, task.getPROJECT_ID());
		String company = delivery.getCompany();
		if ((assignment == null && project == null)
				|| (assignment != null && !company.equalsIgnoreCase(assignment.getCompany()))
				|| (project != null && !company.equalsIgnoreCase(project.getCompany()))) return false;
		long hoursOverdue = java.time.Duration.between(due, now).toHours();
		loginmaster recipient;
		switch (delivery.getStage()) {
			case "ASSIGNEE":
				recipient = assignment == null ? null : activeEmployee(assignment.getAssigneeLoginId(), company);
				break;
			case "TEAM_LEAD":
				recipient = project == null || hoursOverdue < 24 ? null : activeEmployee(project.getTeamLeadLoginId(), company);
				break;
			case "PROJECT_MANAGER":
				recipient = project == null || hoursOverdue < 48 ? null : activeEmployee(project.getProjectManagerLoginId(), company);
				break;
			case "MD":
				recipient = hoursOverdue < 72 ? null : resolveUniqueRole("MD", company);
				break;
			default:
				return false;
		}
		return recipient != null && Integer.valueOf(recipient.getLOGINID()).equals(delivery.getRecipientLoginId());
	}

	private void deliverAssigneeEmail(DaywiseTask task, LocalDateTime due, String company,
			loginmaster recipient, String taskKey, String deadlineKey, LocalDateTime now) {
		String eventKey = sha256(company + "|" + task.getSR_NO() + "|" + deadlineKey
				+ "|ASSIGNEE|" + recipient.getLOGINID() + "|EMAIL");
		@SuppressWarnings("unchecked")
		List<TaskOverdueDelivery> rows = currentSession().createQuery(
				"FROM TaskOverdueDelivery WHERE EVENT_KEY = :eventKey")
				.setParameter("eventKey", eventKey).list();
		TaskOverdueDelivery delivery = rows.isEmpty() ? new TaskOverdueDelivery() : rows.get(0);
		if (!rows.isEmpty() && "DELIVERED".equalsIgnoreCase(delivery.getDeliveryStatus())) return;
		if (delivery.getRetryAt() != null && delivery.getRetryAt().isAfter(now)) return;

		delivery.setEventKey(eventKey);
		delivery.setCompany(company);
		delivery.setTaskSrNo(task.getSR_NO());
		delivery.setTaskKey(taskKey);
		delivery.setDueAt(due);
		delivery.setDeadlineKey(deadlineKey);
		delivery.setStage("ASSIGNEE");
		delivery.setRecipientKey(Integer.toString(recipient.getLOGINID()));
		delivery.setRecipientLoginId(recipient.getLOGINID());
		delivery.setRecipientName(trim(recipient.getFULL_NAME()));
		delivery.setRecipientEmail(trim(recipient.getEMAIL()));
		delivery.setChannel("EMAIL");
		delivery.setMessage("Task " + taskKey + " passed its deadline " + due + ".");
		if (delivery.getSrNo() == 0L) delivery.setCreatedAt(now);
		delivery.setUpdatedAt(now);
		delivery.setLastAttemptAt(now);
		delivery.setAttempts(delivery.getAttempts() + 1);

		mail_config config = findMailConfig(company);
		String address = trim(recipient.getEMAIL());
		if (config == null || address.isEmpty()) {
			delivery.setDeliveryStatus("UNCONFIGURED");
			delivery.setLastError(config == null ? "Company mail configuration is missing" : "Recipient email is missing");
			delivery.setRetryAt(now.plusMinutes(60));
		} else {
			try {
				sendOverdueEmail(config, recipient.getFULL_NAME(), address, taskKey, due);
				delivery.setDeliveryStatus("DELIVERED");
				delivery.setDeliveredAt(now);
				delivery.setLastError(null);
				delivery.setRetryAt(null);
			} catch (Exception ex) {
				delivery.setDeliveryStatus("FAILED");
				delivery.setLastError("SMTP delivery failed");
				delivery.setRetryAt(now.plusMinutes(15));
			}
		}
		if (rows.isEmpty()) currentSession().save(delivery);
	}

	@SuppressWarnings("unchecked")
	private mail_config findMailConfig(String company) {
		List<mail_config> rows = currentSession().createQuery(
				"FROM mail_config WHERE COMPANY = :company ORDER BY SNO DESC")
				.setParameter("company", company).setMaxResults(1).list();
		return rows.isEmpty() ? null : rows.get(0);
	}

	private static void sendOverdueEmail(mail_config config, String name, String address,
			String taskKey, LocalDateTime due) throws Exception {
		String host = trim(config.getHOST());
		String username = trim(config.getE_MAIL());
		String password = config.getPASSWRD() == null ? "" : config.getPASSWRD();
		String from = trim(config.getSENDERID()).isEmpty() ? username : trim(config.getSENDERID());
		if (host.isEmpty() || username.isEmpty() || password.isEmpty() || from.isEmpty()) {
			throw new IllegalStateException("Company SMTP configuration is incomplete");
		}
		int port = config.getPORT() > 0 ? config.getPORT() : 587;
		boolean auth = !"false".equalsIgnoreCase(trim(config.getAUTHO()));
		boolean tls = !"false".equalsIgnoreCase(trim(config.getSTART_TLS()));
		java.util.Properties props = new java.util.Properties();
		props.put("mail.smtp.host", host);
		props.put("mail.smtp.port", Integer.toString(port));
		props.put("mail.smtp.auth", Boolean.toString(auth));
		props.put("mail.smtp.starttls.enable", Boolean.toString(tls));
		props.put("mail.smtp.ssl.protocols", "TLSv1.2");
		props.put("mail.smtp.connectiontimeout", "10000");
		props.put("mail.smtp.timeout", "10000");
		props.put("mail.smtp.writetimeout", "10000");
		if (port == 465) props.put("mail.smtp.ssl.enable", "true");
		javax.mail.Session session = auth
				? javax.mail.Session.getInstance(props, new javax.mail.Authenticator() {
					@Override protected javax.mail.PasswordAuthentication getPasswordAuthentication() {
						return new javax.mail.PasswordAuthentication(username, password);
					}
				})
				: javax.mail.Session.getInstance(props);
		javax.mail.internet.MimeMessage message = new javax.mail.internet.MimeMessage(session);
		message.setFrom(new javax.mail.internet.InternetAddress(from));
		message.setRecipients(javax.mail.Message.RecipientType.TO, javax.mail.internet.InternetAddress.parse(address));
		message.setSubject("Overdue task: " + taskKey, "UTF-8");
		message.setText("Hello " + (trim(name).isEmpty() ? "" : trim(name) + ",\n\n")
				+ "Task " + taskKey + " passed its deadline " + due + ".\n"
				+ "Please review it in the mobile app.", "UTF-8");
		javax.mail.Transport.send(message);
	}

	private loginmaster resolveReportingManager(loginmaster assignee) {
		List<loginmaster> companyUsers = currentSession().createQuery(
				"FROM loginmaster WHERE COMPANY = :company", loginmaster.class)
				.setParameter("company", assignee.getCOMPANY()).list();
		return MobileReportingLine.resolveManager(assignee, companyUsers);
	}

	@SuppressWarnings("unchecked")
	private loginmaster resolveUniqueRole(String role, String company) {
		List<loginmaster> rows = currentSession().createQuery(
				"FROM loginmaster WHERE COMPANY = :company AND LOWER(ROLE_TYPE) = :role "
				+ "AND LOWER(TRIM(ACTIVE_STATUS)) IN ('true','active','yes','1')")
				.setParameter("company", company).setParameter("role", role.toLowerCase(Locale.ROOT)).list();
		return rows.size() == 1 ? rows.get(0) : null;
	}

	@SuppressWarnings("unchecked")
	private loginmaster resolveAccount(MobileUserClaims actor) {
		String username = trim(actor.getUsername());
		String company = trim(actor.getCompany());
		if (username.isEmpty() || company.isEmpty()) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Authenticated account scope is incomplete");
		}
		List<loginmaster> accounts = currentSession().createQuery(
				"FROM loginmaster WHERE USERNAME = :username AND COMPANY = :company")
				.setParameter("username", username).setParameter("company", company).list();
		if (accounts.size() != 1) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "account_unresolved", "Authenticated account could not be resolved uniquely");
		}
		return accounts.get(0);
	}

	static LocalDateTime parseDeadline(String raw) {
		String value = trim(raw);
		if (value.isEmpty()) return null;
		try {
			return OffsetDateTime.parse(value).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
		} catch (DateTimeParseException ignored) {
			return null;
		}
	}

	private Session currentSession() { return sessionFactory.getCurrentSession(); }
	private static String trim(String value) { return value == null ? "" : value.trim(); }
	private static String sha256(String value) {
		try {
			byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
			StringBuilder out = new StringBuilder(64);
			for (byte b : bytes) out.append(String.format("%02x", b));
			return out.toString();
		} catch (Exception ex) { throw new IllegalStateException("SHA-256 is unavailable", ex); }
	}
}
