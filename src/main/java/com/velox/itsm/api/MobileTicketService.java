package com.velox.itsm.api;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.hibernate.Query;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.velox.itsm.model.ticket;
import com.velox.itsm.model.ticket_tracking;

/**
 * Queries and updates Helpdesk TICKET and TICKET_TRACKING tables in scm7 for mobile clients.
 */
@Service
@Transactional
public class MobileTicketService {

	private static final DateTimeFormatter TICKET_DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
	private static final DateTimeFormatter TICKET_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");
	private static final DateTimeFormatter ACTIVITY_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss");

	private final SessionFactory sessionFactory;

	public MobileTicketService(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> listTickets(String statusFilter, MobileUserClaims user) {
		String company = trimOrEmpty(user.getCompany());
		String filter = trimOrEmpty(statusFilter);
		boolean requesterOnly = "User".equalsIgnoreCase(trimOrEmpty(user.getRole()));

		StringBuilder hql = new StringBuilder("FROM ticket WHERE 1=1 ");
		if (!company.isEmpty()) {
			hql.append("AND T_COMPANY = :company ");
		}
		if (requesterOnly) {
			hql.append("AND T_REQUESTER = :username ");
		}
		if (!filter.isEmpty()) {
			hql.append("AND STATUS = :status ");
		}
		hql.append("ORDER BY T_SRNO DESC");

		Query query = currentSession().createQuery(hql.toString());
		if (!company.isEmpty()) {
			query.setParameter("company", company);
		}
		if (requesterOnly) {
			query.setParameter("username", user.getUsername());
		}
		if (!filter.isEmpty()) {
			query.setParameter("status", filter);
		}
		query.setMaxResults(100);

		List<ticket> rows = query.list();
		List<Map<String, Object>> ticketList = new ArrayList<>(rows.size());
		Map<String, Integer> byStatus = new LinkedHashMap<>();

		for (ticket t : rows) {
			ticketList.add(toTicketMap(t));
			String st = nonEmptyOrDefault(t.getSTATUS(), "Unknown");
			byStatus.put(st, byStatus.getOrDefault(st, 0) + 1);
		}

		Map<String, Object> summary = new LinkedHashMap<>();
		summary.put("total", ticketList.size());
		summary.put("byStatus", byStatus);

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("summary", summary);
		response.put("tickets", ticketList);
		return response;
	}

	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getTicketDetail(String idOrTicketId, MobileUserClaims user) {
		ticket t = requireAuthorizedTicket(idOrTicketId, user);
		String tid = resolvedTicketId(t);

		Query trackQuery = currentSession().createQuery(
				"FROM ticket_tracking WHERE T_ID = :tid ORDER BY SR_NO DESC");
		trackQuery.setParameter("tid", tid);
		trackQuery.setMaxResults(50);
		List<ticket_tracking> trackingRows = trackQuery.list();

		List<Map<String, Object>> tracking = new ArrayList<>(trackingRows.size());
		for (ticket_tracking tr : trackingRows) {
			tracking.add(toTrackingMap(tr));
		}

		Map<String, Object> detail = toTicketMap(t);
		detail.put("tracking", tracking);
		return detail;
	}

	public Map<String, Object> createTicket(MobileCreateTicketRequest req, MobileUserClaims user) {
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Ticket payload is required");
		}
		String subject = trimOrEmpty(req.getSubject());
		String description = trimOrEmpty(req.getDescription());
		if (subject.isEmpty() || description.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"subject and description are required");
		}

		Integer maxSrNo = (Integer) currentSession()
				.createQuery("SELECT MAX(T_SRNO) FROM ticket")
				.uniqueResult();
		int nextSrNo = maxSrNo == null ? 1 : maxSrNo + 1;
		String tid = "INC-" + nextSrNo;

		LocalDateTime now = LocalDateTime.now();
		String dateStr = now.format(TICKET_DATE_FORMAT);
		String timeStr = now.format(TICKET_TIME_FORMAT);
		String activityStr = now.format(ACTIVITY_FORMAT);

		ticket t = new ticket();
		t.setT_SRNO(nextSrNo);
		t.setT_ID(tid);
		t.setT_DATE(dateStr);
		t.setT_RAISE_TIME(timeStr);
		t.setCURRENT_ACTIVITY_TIME(activityStr);
		t.setT_REQUESTER(user.getUsername());
		t.setT_REQUESTER_FULLNAME(nonEmptyOrDefault(user.getFullname(), user.getUsername()));
		t.setT_COMPANY(nonEmptyOrDefault(user.getCompany(), "NA"));
		t.setT_BRANCH(nonEmptyOrDefault(req.getBranch(), nonEmptyOrDefault(user.getBranch(), "NA")));
		t.setT_DEPARTMENT(nonEmptyOrDefault(req.getDepartment(), nonEmptyOrDefault(user.getDepartment(), "NA")));
		t.setT_CATEGORY(nonEmptyOrDefault(req.getCategory(), "General"));
		t.setT_SUBCAT1(nonEmptyOrDefault(req.getSubCategory1(), "NA"));
		t.setT_SUBCAT2(nonEmptyOrDefault(req.getSubCategory2(), "NA"));
		t.setT_SUBJECT(subject);
		t.setT_DESC(description);
		t.setSTATUS("New");
		t.setPRIORITY(nonEmptyOrDefault(req.getPriority(), "Medium"));
		t.setSEVERITY(nonEmptyOrDefault(req.getSeverity(), "Medium"));
		t.setREQUEST_MODE("Mobile");
		t.setRAISED_BY_USERNAME(user.getUsername());
		t.setRAISED_BY_FULLNAME(nonEmptyOrDefault(user.getFullname(), user.getUsername()));
		t.setRAISED_BY_COMPANY(nonEmptyOrDefault(user.getCompany(), "NA"));
		currentSession().save(t);

		ticket_tracking tr = saveTrackingEntry(t, "New", "Ticket raised from mobile", activityStr, user);

		Map<String, Object> result = toTicketMap(t);
		List<Map<String, Object>> tracking = new ArrayList<>(1);
		tracking.add(toTrackingMap(tr));
		result.put("tracking", tracking);
		return result;
	}

	public Map<String, Object> addComment(
			String idOrTicketId, MobileTicketCommentRequest req, MobileUserClaims user) {
		if (req == null || trimOrEmpty(req.getMessage()).isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "message is required");
		}
		ticket t = requireAuthorizedTicket(idOrTicketId, user);
		String message = trimOrEmpty(req.getMessage());
		String requestedStatus = trimOrEmpty(req.getStatus());

		String activityStr = LocalDateTime.now().format(ACTIVITY_FORMAT);
		String effectiveStatus = requestedStatus.isEmpty()
				? nonEmptyOrDefault(t.getSTATUS(), "New")
				: requestedStatus;

		if (!requestedStatus.isEmpty()) {
			t.setSTATUS(effectiveStatus);
		}
		t.setCURRENT_ACTIVITY_TIME(activityStr);
		currentSession().update(t);

		ticket_tracking tr = saveTrackingEntry(t, effectiveStatus, message, activityStr, user);
		return toTrackingMap(tr);
	}

	private ticket_tracking saveTrackingEntry(
			ticket t, String status, String message, String activityDateTime, MobileUserClaims user) {
		Integer maxTrack = (Integer) currentSession()
				.createQuery("SELECT MAX(SR_NO) FROM ticket_tracking")
				.uniqueResult();
		int nextTrackSr = maxTrack == null ? 1 : maxTrack + 1;

		ticket_tracking tr = new ticket_tracking();
		tr.setSR_NO(nextTrackSr);
		tr.setT_ID(resolvedTicketId(t));
		tr.setACTIVITY_DATE(activityDateTime);
		tr.setACTIVITY_DATE_TIME(activityDateTime);
		tr.setACTIVITY_NAME(user.getUsername());
		tr.setACTIVITY_NAME_COMPANY(nonEmptyOrDefault(user.getCompany(), "NA"));
		tr.setCATEGORY(nonEmptyOrDefault(t.getT_CATEGORY(), "NA"));
		tr.setSUBCATEGORY1(nonEmptyOrDefault(t.getT_SUBCAT1(), "NA"));
		tr.setSUBCATEGORY2(nonEmptyOrDefault(t.getT_SUBCAT2(), "NA"));
		tr.setSUBJECT(nonEmptyOrDefault(t.getT_SUBJECT(), "NA"));
		tr.setSTATUS(status);
		tr.setPRIORITY(nonEmptyOrDefault(t.getPRIORITY(), "Medium"));
		tr.setSEVERITY(nonEmptyOrDefault(t.getSEVERITY(), "Medium"));
		tr.setMESSAGE(message);
		tr.setTICKET_RAISED_NAME(nonEmptyOrDefault(t.getT_REQUESTER(), user.getUsername()));
		tr.setTICKET_RAISED_NAME_COMPANY(nonEmptyOrDefault(t.getT_COMPANY(), "NA"));
		currentSession().save(tr);
		return tr;
	}

	@SuppressWarnings("unchecked")
	private ticket requireAuthorizedTicket(String idOrTicketId, MobileUserClaims user) {
		String key = trimOrEmpty(idOrTicketId);
		if (key.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Ticket ID is required");
		}
		ticket found = null;
		if (key.matches("\\d+")) {
			found = currentSession().get(ticket.class, Integer.parseInt(key));
		}
		if (found == null) {
			Query q = currentSession().createQuery("FROM ticket WHERE T_ID = :tid");
			q.setParameter("tid", key);
			q.setMaxResults(1);
			List<ticket> matches = q.list();
			if (!matches.isEmpty()) {
				found = matches.get(0);
			}
		}
		if (found == null) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "ticket_not_found", "Ticket not found");
		}
		String company = trimOrEmpty(user.getCompany());
		if (!company.isEmpty() && !company.equalsIgnoreCase(trimOrEmpty(found.getT_COMPANY()))) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have access to this ticket");
		}
		if ("User".equalsIgnoreCase(trimOrEmpty(user.getRole()))
				&& !trimOrEmpty(user.getUsername()).equalsIgnoreCase(trimOrEmpty(found.getT_REQUESTER()))) {
			throw new MobileApiException(HttpStatus.FORBIDDEN, "forbidden",
					"You do not have access to this ticket");
		}
		return found;
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	private static String resolvedTicketId(ticket t) {
		String tid = trimOrEmpty(t.getT_ID());
		return tid.isEmpty() ? "TICKET-" + t.getT_SRNO() : tid;
	}

	private static Map<String, Object> toTicketMap(ticket t) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", t.getT_SRNO());
		map.put("ticketId", resolvedTicketId(t));
		map.put("subject", nonEmptyOrDefault(t.getT_SUBJECT(), "NA"));
		map.put("description", nonEmptyOrDefault(t.getT_DESC(), ""));
		map.put("status", nonEmptyOrDefault(t.getSTATUS(), "NA"));
		map.put("priority", nonEmptyOrDefault(t.getPRIORITY(), "NA"));
		map.put("severity", nonEmptyOrDefault(t.getSEVERITY(), "NA"));
		map.put("category", nonEmptyOrDefault(t.getT_CATEGORY(), "NA"));
		map.put("subCategory1", nonEmptyOrDefault(t.getT_SUBCAT1(), "NA"));
		map.put("subCategory2", nonEmptyOrDefault(t.getT_SUBCAT2(), "NA"));
		map.put("requester", nonEmptyOrDefault(t.getT_REQUESTER(), "NA"));
		map.put("requesterName", nonEmptyOrDefault(t.getT_REQUESTER_FULLNAME(), "NA"));
		map.put("company", nonEmptyOrDefault(t.getT_COMPANY(), "NA"));
		map.put("branch", nonEmptyOrDefault(t.getT_BRANCH(), "NA"));
		map.put("department", nonEmptyOrDefault(t.getT_DEPARTMENT(), "NA"));
		map.put("date", nonEmptyOrDefault(t.getT_DATE(), "NA"));
		map.put("raiseTime", nonEmptyOrDefault(t.getT_RAISE_TIME(), "NA"));
		map.put("lastActivityTime", nonEmptyOrDefault(t.getCURRENT_ACTIVITY_TIME(), "NA"));
		map.put("requestMode", nonEmptyOrDefault(t.getREQUEST_MODE(), "NA"));
		return map;
	}

	private static Map<String, Object> toTrackingMap(ticket_tracking tr) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", tr.getSR_NO());
		map.put("ticketId", nonEmptyOrDefault(tr.getT_ID(), "NA"));
		map.put("status", nonEmptyOrDefault(tr.getSTATUS(), "NA"));
		map.put("message", nonEmptyOrDefault(tr.getMESSAGE(), ""));
		map.put("actor", nonEmptyOrDefault(tr.getACTIVITY_NAME(), "NA"));
		map.put("activityDate", nonEmptyOrDefault(tr.getACTIVITY_DATE(), "NA"));
		return map;
	}

	private static String nonEmptyOrDefault(String value, String fallback) {
		return (value == null || value.trim().isEmpty()) ? fallback : value.trim();
	}

	private static String trimOrEmpty(String value) {
		return value == null ? "" : value.trim();
	}
}
