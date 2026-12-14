package com.velox.itsm.api;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.velox.itsm.model.DaywiseTask;

/** Completion review for tasks and directory accounts explicitly enrolled in the workflow. */
@Service
public class MobileTaskCompletionService {
	static final String REVIEW_CAPABILITY = "tasks.completion.review";
	static final int PAGE_SIZE = 30;
	private static final String SCOPES = "SELECT * FROM mobile_task_completion";
	private static final String EVENTS = "SELECT * FROM mobile_task_completion_event";
	private static final RowMapper<Scope> SCOPE_ROW = (row, index) -> new Scope(row);
	private static final RowMapper<Event> EVENT_ROW = (row, index) -> new Event(row);
	private final JdbcTemplate jdbc;
	private final NamedParameterJdbcTemplate namedJdbc;
	private final boolean enabled;

	public MobileTaskCompletionService(DataSource source,
			@Value("${scm.mobile.task-completion.enabled:false}") boolean enabled) {
		this.jdbc = new JdbcTemplate(source);
		this.namedJdbc = new NamedParameterJdbcTemplate(jdbc);
		this.enabled = enabled;
	}

	boolean isEnabled() {
		return enabled;
	}

	Scope enroll(int taskId, String company, int assigneeId, int leadId, Integer managerId, Integer assignerId) {
		return enroll(taskId, company, assigneeId, leadId, managerId, assignerId, null);
	}

	Scope enroll(int taskId, String company, int assigneeId, int leadId, Integer managerId, Integer assignerId,
			String adminEscalatedAt) {
		if (!enabled) {
			return null;
		}
		String trimmedCompany = company == null ? "" : company.trim();
		if (taskId <= 0 || trimmedCompany.isEmpty() || trimmedCompany.length() > 500) {
			throw invalid("Valid task ID and company are required for completion enrollment");
		}
		if (assigneeId <= 0 || leadId <= 0) {
			throw invalid("Valid assignee and Team Lead IDs are required for completion enrollment");
		}
		if (leadId == assigneeId) {
			throw invalid("Team Lead must be different from the assigned developer");
		}
		if (managerId != null && (managerId <= 0 || managerId == assigneeId || managerId == leadId)) {
			throw invalid("Reporting Manager must be a valid employee distinct from the assignee and Team Lead");
		}
		if (assignerId != null && assignerId <= 0) {
			throw invalid("Assigner ID must be positive when provided");
		}
		String escalated = adminEscalatedAt == null || adminEscalatedAt.isBlank() ? null : adminEscalatedAt.trim();
		if (escalated != null && escalated.length() > 35) {
			throw invalid("Escalation timestamp must be at most 35 characters");
		}
		if (!accountInCompany(assigneeId, trimmedCompany)
				|| !accountInCompany(leadId, trimmedCompany)
				|| (managerId != null && !accountInCompany(managerId, trimmedCompany))
				|| (assignerId != null && !accountInCompany(assignerId, trimmedCompany))) {
			throw invalid("All task completion participants must belong to the authenticated company");
		}
		if (scope(taskId, true) != null) {
			throw conflict("Task is already enrolled in completion approval");
		}
		jdbc.update("INSERT INTO mobile_task_completion"
				+ " (task_id, company_name, assignee_id, lead_id, manager_id, assigner_id,"
				+ " admin_escalated_at, stage, revision, attempt, manager_required)"
				+ " VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, 0, FALSE)",
				taskId, trimmedCompany, assigneeId, leadId, managerId, assignerId, escalated, Stage.OPEN.name());
		return scope(taskId, false);
	}

	boolean markAdminEscalated(int taskId, String escalatedAt) {
		if (!enabled || taskId <= 0) {
			return false;
		}
		String timestamp = escalatedAt == null || escalatedAt.isBlank()
				? Instant.now().toString()
				: escalatedAt.trim();
		if (timestamp.length() > 35) {
			throw invalid("Escalation timestamp must be at most 35 characters");
		}
		return jdbc.update("UPDATE mobile_task_completion SET admin_escalated_at = ?"
				+ " WHERE task_id = ? AND admin_escalated_at IS NULL", timestamp, taskId) > 0;
	}

	Scope scope(int taskId, boolean lock) {
		if (!enabled) {
			return null;
		}
		List<Scope> rows = jdbc.query(SCOPES + " WHERE task_id = ?" + (lock ? " FOR UPDATE" : ""), SCOPE_ROW, taskId);
		return rows.isEmpty() ? null : rows.get(0);
	}

	Map<Integer, Scope> scopes(Collection<Integer> taskIds) {
		if (!enabled || taskIds.isEmpty()) {
			return Map.of();
		}
		Map<Integer, Scope> result = new HashMap<>();
		List<Integer> ids = new ArrayList<>(taskIds);
		for (int start = 0; start < ids.size(); start += 500) {
			List<Integer> batch = ids.subList(start, Math.min(start + 500, ids.size()));
			for (Scope scope : namedJdbc.query(SCOPES + " WHERE task_id IN (:ids)", Map.of("ids", batch), SCOPE_ROW)) {
				result.put(scope.taskId, scope);
			}
		}
		return result;
	}

	List<Integer> taskIdsForParticipant(Actor actor, boolean assignedBy) {
		if (!enabled || actor == null) {
			return List.of();
		}
		String column = assignedBy ? "assigner_id" : "assignee_id";
		return jdbc.queryForList(
				"SELECT task_id FROM mobile_task_completion WHERE LOWER(company_name) = LOWER(?) AND " + column + " = ?",
				Integer.class, actor.company, actor.id);
	}

	Actor actor(MobileUserClaims claims) {
		if (!enabled || claims.getUsername() == null || claims.getCompany() == null
				|| claims.getUsername().isBlank() || claims.getCompany().isBlank()) {
			return null;
		}
		List<Actor> rows = jdbc.query("SELECT LOGINID, COMPANY, USERNAME, FULL_NAME FROM LOGINMASTER"
				+ " WHERE LOWER(USERNAME) = LOWER(?) AND LOWER(COMPANY) = LOWER(?)",
				(row, index) -> new Actor(row.getInt("LOGINID"), row.getString("COMPANY"),
						row.getString("USERNAME"), row.getString("FULL_NAME")),
				claims.getUsername(), claims.getCompany());
		if (rows.size() != 1) {
			return null;
		}
		Actor actor = rows.get(0);
		return claims.getCompany().equalsIgnoreCase(actor.company) && claims.getUsername().equalsIgnoreCase(actor.username)
				&& actor.name != null && !actor.name.isBlank() ? actor : null;
	}

	@Transactional(readOnly = true)
	public List<String> permissions(MobileUserClaims claims) {
		List<String> permissions = new ArrayList<>(claims.getPermissions());
		permissions.removeIf(REVIEW_CAPABILITY::equals);
		Actor actor = actor(claims);
		if (actor != null && hasReviewerScope(actor)) {
			permissions.add(REVIEW_CAPABILITY);
		}
		return permissions;
	}

	List<Scope> reviewPage(Actor actor, String after) {
		if (!enabled) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "not_found", "Task completion reviews are unavailable");
		}
		if (actor == null || !hasReviewerScope(actor)) {
			throw forbidden();
		}
		int before = parseCursor(after);
		String filter = " WHERE LOWER(company_name) = LOWER(?)"
				+ " AND ((stage = 'LEAD_REVIEW' AND lead_id = ?) OR (stage = 'MANAGER_REVIEW' AND manager_id = ?))";
		String order = " ORDER BY task_id DESC LIMIT " + (PAGE_SIZE + 1);
		return before == 0
				? jdbc.query(SCOPES + filter + order, SCOPE_ROW, actor.company, actor.id, actor.id)
				: jdbc.query(SCOPES + filter + " AND task_id < ?" + order, SCOPE_ROW, actor.company, actor.id, actor.id, before);
	}

	private boolean hasReviewerScope(Actor actor) {
		return !jdbc.queryForList("SELECT task_id FROM mobile_task_completion WHERE LOWER(company_name) = LOWER(?)"
				+ " AND (lead_id = ? OR manager_id = ?) LIMIT 1", Integer.class, actor.company, actor.id, actor.id).isEmpty();
	}

	private static int parseCursor(String after) {
		if (after == null) {
			return 0;
		}
		try {
			int id = Integer.parseInt(after);
			if (id > 0 && Integer.toString(id).equals(after)) {
				return id;
			}
		} catch (NumberFormatException ignored) {
			// Fall through to the invalid-request response.
		}
		throw invalid("Invalid completion review cursor");
	}

	Map<String, Object> view(Scope scope, DaywiseTask task, Actor actor) {
		if (!scope.canRead(actor) || (isClosed(task) && scope.stage != Stage.COMPLETED)) {
			return null;
		}
		boolean managerRequired = scope.managerRequired
				|| (scope.stage == Stage.OPEN || scope.stage == Stage.CHANGES_REQUESTED) && scope.adminEscalated;
		return snapshot(scope, scope.stage, scope.revision, scope.attempt, managerRequired,
				isOpen(task) && canSubmit(scope, actor) && validReviewers(scope, managerRequired),
				isOpen(task) && scope.canReview(actor));
	}

	Map<String, Object> transition(Scope scope, DaywiseTask task, Actor actor, String revision,
			String requestKey, String action, String rawNote, Runnable closeTask) {
		if (!scope.canRead(actor)) {
			throw forbidden();
		}
		if (!"submit".equals(action) && !"approve".equals(action) && !"return".equals(action)) {
			throw invalid("Use approve or return for a completion decision");
		}
		if (revision == null || !revision.matches("0|[1-9][0-9]{0,17}")) {
			throw invalid("A valid completion revision is required");
		}
		if (requestKey == null || !requestKey.matches("[A-Za-z0-9_-]{1,128}")) {
			throw invalid("A valid Idempotency-Key header is required");
		}
		String note = rawNote == null ? "" : rawNote.trim();
		if (note.length() > 255 || ("return".equals(action) && note.isEmpty())) {
			throw invalid("A return reason is required and notes must be at most 255 characters");
		}

		boolean submitting = "submit".equals(action);
		if (submitting ? actor.id != scope.assigneeId : !scope.isReviewer(actor)) {
			throw forbidden();
		}
		List<Event> receipts = jdbc.query(EVENTS + " WHERE task_id = ? AND actor_id = ? AND request_key = ?",
				EVENT_ROW, scope.taskId, actor.id, requestKey);
		if (!receipts.isEmpty()) {
			Event event = receipts.get(0);
			if (!action.equals(event.action) || !revision.equals(String.valueOf(event.revision - 1))
					|| !note.equals(event.note) || !scope.mayReplay(event, actor)) {
				throw conflict("The completion request conflicts with a recorded action");
			}
			return snapshot(scope, event.stage, event.revision, event.attempt, event.managerRequired, false, false);
		}
		if (!revision.equals(String.valueOf(scope.revision)) || !isOpen(task)) {
			throw conflict("The task or approval stage has changed");
		}

		Stage target;
		String eventKind;
		long attempt = scope.attempt;
		boolean managerRequired = scope.managerRequired;
		if (submitting) {
			if (!canSubmit(scope, actor)) {
				throw conflict("This task already has a completion submission");
			}
			managerRequired |= scope.adminEscalated;
			if (!validReviewers(scope, managerRequired)) {
				throw conflict("This task is missing an eligible completion reviewer");
			}
			target = Stage.LEAD_REVIEW;
			eventKind = "submitted";
			attempt = scope.revision + 1;
		} else {
			if (!scope.canReview(actor)) {
				throw forbidden();
			}
			if ("return".equals(action)) {
				target = Stage.CHANGES_REQUESTED;
				eventKind = "returned";
			} else if (scope.stage == Stage.LEAD_REVIEW) {
				if (managerRequired && !validReviewers(scope, true)) {
					throw conflict("This task is missing an eligible Reporting Manager");
				}
				target = managerRequired ? Stage.MANAGER_REVIEW : Stage.COMPLETED;
				eventKind = "leadApproval";
			} else {
				target = Stage.COMPLETED;
				eventKind = "managerApproval";
			}
		}

		long next = scope.revision + 1;
		jdbc.update("UPDATE mobile_task_completion SET stage = ?, revision = ?, attempt = ?, manager_required = ? WHERE task_id = ?",
				target.name(), next, attempt, managerRequired, scope.taskId);
		jdbc.update("INSERT INTO mobile_task_completion_event"
				+ " (task_id, revision, attempt, actor_id, actor_name, action, event_kind, event_at, note, request_key,"
				+ " prior_stage, result_stage, manager_required) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
				scope.taskId, next, attempt, actor.id, actor.name, action, eventKind, Instant.now().toString(), note,
				requestKey, scope.stage.name(), target.name(), managerRequired);
		if (target == Stage.COMPLETED) {
			closeTask.run();
		}
		return snapshot(scope, target, next, attempt, managerRequired, false, false);
	}

	private Map<String, Object> snapshot(Scope scope, Stage stage, long revision, long attempt,
			boolean managerRequired, boolean canSubmit, boolean canReview) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("stage", stage.name());
		result.put("revision", String.valueOf(revision));
		result.put("managerRequired", managerRequired);
		result.put("canSubmit", canSubmit);
		result.put("canReview", canReview);
		for (String key : List.of("submitted", "leadApproval", "managerApproval", "returned")) {
			result.put(key, null);
		}
		if (attempt != 0) {
			for (Event event : jdbc.query(EVENTS + " WHERE task_id = ? AND attempt = ? AND revision <= ? ORDER BY revision",
					EVENT_ROW, scope.taskId, attempt, revision)) {
				result.put(event.kind, Map.of("by", event.actorName, "at", event.at, "note", event.note));
			}
		}
		return result;
	}

	private boolean validReviewers(Scope scope, boolean managerRequired) {
		return accountInCompany(scope.leadId, scope.company)
				&& (!managerRequired || scope.managerId != null && accountInCompany(scope.managerId, scope.company));
	}

	private boolean accountInCompany(int id, String company) {
		List<String> matches = jdbc.queryForList("SELECT COMPANY FROM LOGINMASTER WHERE LOGINID = ?"
				+ " AND FULL_NAME IS NOT NULL AND TRIM(FULL_NAME) <> ''", String.class, id);
		return matches.size() == 1 && company.equalsIgnoreCase(matches.get(0));
	}

	private static boolean canSubmit(Scope scope, Actor actor) {
		return actor.id == scope.assigneeId && (scope.stage == Stage.OPEN || scope.stage == Stage.CHANGES_REQUESTED);
	}

	static boolean isClosed(DaywiseTask task) {
		String status = task.getSTATUS() == null ? "" : task.getSTATUS().trim();
		return "Completed".equalsIgnoreCase(status) || "Closed".equalsIgnoreCase(status);
	}

	private static boolean isOpen(DaywiseTask task) {
		String status = task.getSTATUS() == null ? "" : task.getSTATUS().trim();
		return !isClosed(task) && !"Cancelled".equalsIgnoreCase(status) && !"Canceled".equalsIgnoreCase(status)
				&& !status.isEmpty() && !"NA".equalsIgnoreCase(status);
	}

	static MobileApiException conflict(String message) {
		return new MobileApiException(HttpStatus.CONFLICT, "task-completion-conflict", message);
	}

	static MobileApiException forbidden() {
		return new MobileApiException(HttpStatus.FORBIDDEN, "forbidden", "You do not have access to this completion action");
	}

	private static MobileApiException invalid(String message) {
		return new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", message);
	}

	enum Stage { OPEN, LEAD_REVIEW, MANAGER_REVIEW, COMPLETED, CHANGES_REQUESTED }

	static final class Actor {
		final int id;
		final String company;
		final String username;
		final String name;

		Actor(int id, String company, String username, String name) {
			this.id = id;
			this.company = company;
			this.username = username;
			this.name = name;
		}
	}

	static final class Scope {
		final int taskId;
		final String company;
		final int assigneeId;
		final int leadId;
		final Integer managerId;
		final Integer assignerId;
		final boolean adminEscalated;
		final boolean managerRequired;
		final Stage stage;
		final long revision;
		final long attempt;

		Scope(ResultSet row) throws SQLException {
			taskId = row.getInt("task_id");
			company = row.getString("company_name");
			assigneeId = row.getInt("assignee_id");
			leadId = row.getInt("lead_id");
			managerId = row.getObject("manager_id", Integer.class);
			assignerId = row.getObject("assigner_id", Integer.class);
			adminEscalated = row.getString("admin_escalated_at") != null;
			managerRequired = row.getBoolean("manager_required");
			stage = Stage.valueOf(row.getString("stage"));
			revision = row.getLong("revision");
			attempt = row.getLong("attempt");
		}

		boolean canRead(Actor actor) {
			return actor != null && company.equalsIgnoreCase(actor.company)
					&& (actor.id == assigneeId || isReviewer(actor) || Objects.equals(assignerId, actor.id));
		}

		boolean canWriteProgress(Actor actor) {
			return actor != null && actor.id == assigneeId && (stage == Stage.OPEN || stage == Stage.CHANGES_REQUESTED);
		}

		boolean isReviewer(Actor actor) {
			return actor.id == leadId || Objects.equals(managerId, actor.id);
		}

		boolean canReview(Actor actor) {
			return actor.id != assigneeId && (stage == Stage.LEAD_REVIEW && actor.id == leadId
					|| stage == Stage.MANAGER_REVIEW && Objects.equals(managerId, actor.id));
		}

		boolean mayReplay(Event event, Actor actor) {
			if ("submitted".equals(event.kind)) {
				return actor.id == assigneeId;
			}
			return event.priorStage == Stage.LEAD_REVIEW ? actor.id == leadId : Objects.equals(managerId, actor.id);
		}
	}

	private static final class Event {
		final long revision;
		final long attempt;
		final String action;
		final String kind;
		final String actorName;
		final String at;
		final String note;
		final Stage stage;
		final boolean managerRequired;
		final Stage priorStage;

		Event(ResultSet row) throws SQLException {
			revision = row.getLong("revision");
			attempt = row.getLong("attempt");
			action = row.getString("action");
			kind = row.getString("event_kind");
			actorName = row.getString("actor_name");
			at = row.getString("event_at");
			note = row.getString("note");
			stage = Stage.valueOf(row.getString("result_stage"));
			managerRequired = row.getBoolean("manager_required");
			priorStage = Stage.valueOf(row.getString("prior_stage"));
		}
	}
}
