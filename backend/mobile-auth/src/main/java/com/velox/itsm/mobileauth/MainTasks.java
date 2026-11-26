package com.velox.itsm.mobileauth;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.web.util.HtmlUtils;

final class MainTasks {
    private static final int PAGE_SIZE = 30;
    private static final String SCOPE = " FROM scm_mobile_project_access a JOIN ProjectData p ON p.SR_NO=a.PROJECT_ID"
        + " WHERE a.LOGIN_ID=? AND a.COMPANY_CODE=? AND a.PROJECT_ID=?";

    private MainTasks() {}

    static boolean validPage(JSONObject input) {
        boolean paged = input.has("before");
        return AssignedTasks.validId(input.opt("id")) && input.length() == (paged ? 2 : 1)
            && (!paged || AssignedTasks.validId(input.opt("before")));
    }

    static boolean validOptions(JSONObject input) {
        boolean search = input.has("query");
        return classification(input) && input.length() == (search ? 4 : 3)
            && (!search || (input.opt("query") instanceof String && input.getString("query").length() <= 120));
    }

    private static boolean classification(JSONObject input) {
        return AssignedTasks.validId(input.opt("id")) && label(input, "function", 500) && label(input, "responsibility", 500);
    }

    private static boolean label(JSONObject input, String key, int limit) {
        return input.opt(key) instanceof String && input.getString(key).length() <= limit && !input.getString(key).trim().isEmpty();
    }

    static JSONObject page(Connection db, Accounts.Account actor, JSONObject input) throws SQLException {
        int project = input.getInt("id"), before = input.optInt("before");
        String sql = "SELECT t.SR_NO,t.MODULE_NAME,t.STATUS,t.DEVELOPER_NAME,t.END_DATE,t.DESCRIPTION,t.REMARK"
            + " FROM MainTaskDetails t JOIN scm_mobile_project_main_task m ON m.MAIN_TASK_ID=t.SR_NO"
            + " WHERE EXISTS (SELECT 1" + SCOPE + " AND a.PROJECT_ID=m.PROJECT_ID AND a.COMPANY_CODE=m.COMPANY_CODE)"
            + (before > 0 ? " AND t.SR_NO<?" : "") + " ORDER BY t.SR_NO DESC LIMIT " + (PAGE_SIZE + 1);
        if (!hasScope(db, actor, project, false)) return null;
        try (PreparedStatement query = db.prepareStatement(sql)) {
            bindProject(query, actor, project);
            if (before > 0) query.setInt(4, before);
            try (ResultSet rows = query.executeQuery()) {
                JSONArray items = new JSONArray();
                int last = 0;
                while (items.length() < PAGE_SIZE && rows.next()) {
                    last = rows.getInt("SR_NO");
                    String title = value(rows, "MODULE_NAME");
                    String description = value(rows, "DESCRIPTION"), remark = value(rows, "REMARK");
                    String detail = description.isEmpty() ? remark : remark.isEmpty() ? description : description + "\n\n" + remark;
                    items.put(new JSONObject().put("id", last).put("taskId", last)
                        .put("title", title.isEmpty() ? "Main task M-" + last : title).put("status", value(rows, "STATUS"))
                        .put("actor", value(rows, "DEVELOPER_NAME")).put("date", value(rows, "END_DATE"))
                        .put("detail", detail).put("archiveRevision", JSONObject.NULL));
                }
                Object next = items.length() == PAGE_SIZE && rows.next() ? last : JSONObject.NULL;
                return new JSONObject().put("kind", "project-main-tasks").put("projectId", project).put("items", items).put("next", next);
            }
        }
    }

    static JSONObject options(Connection db, Accounts.Account actor, JSONObject input) throws SQLException {
        int id = input.getInt("id");
        JSONObject project = project(db, actor, id);
        if (project == null) return null;
        if (!matches(input, project)) return TaskAssignments.rejected("task-assignment-conflict");
        List<TaskRoster.Candidate> eligible = new ArrayList<>();
        for (TaskRoster.Candidate candidate : TaskAssignments.projectRoster(db, actor, project)) {
            if (hasRosterGrant(db, actor, id, candidate, false)) eligible.add(candidate);
        }
        return TaskRoster.options(eligible, input.optString("query").trim())
            .put("kind", "task-assignees").put("id", id).put("revision", JSONObject.NULL);
    }

    static Draft draft(JSONObject input) {
        if (input.length() != 10 || !classification(input) || !label(input, "module", 120) || !label(input, "description", 255)
                || !(input.opt("remark") instanceof String) || input.getString("remark").length() > 255
                || !TaskAssignments.token(input.opt("candidate")) || !(input.opt("requestKey") instanceof String)
                || !input.getString("requestKey").matches("[A-Za-z0-9_-]{20,64}")
                || !(input.opt("start") instanceof String) || !(input.opt("due") instanceof String)) return null;
        LocalDate start = TaskDates.parse(input.getString("start")), due = TaskDates.parse(input.getString("due"));
        if (start == null || due == null || due.isBefore(start)) return null;
        Draft draft = new Draft(input, start, due);
        return draft.title.length() <= 255 && draft.description.length() <= 255 && draft.remark.length() <= 255 ? draft : null;
    }

    static JSONObject create(Connection db, Accounts.Account actor, Draft draft) throws SQLException {
        db.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        db.setAutoCommit(false);
        try {
            JSONObject response = createLocked(db, actor, draft);
            db.commit();
            return response;
        } catch (SQLException | RuntimeException failure) {
            db.rollback();
            throw failure;
        }
    }

    private static JSONObject createLocked(Connection db, Accounts.Account actor, Draft draft) throws SQLException {
        if (!hasScope(db, actor, draft.project, true)) return null;
        JSONObject project = project(db, actor, draft.project);
        if (project == null) return null;
        JSONObject previous = receipt(db, actor, draft);
        if (previous != null) return previous;
        if (!matches(draft.input, project)) return TaskAssignments.rejected("task-assignment-conflict");
        TaskRoster.Candidate candidate = TaskRoster.find(TaskAssignments.projectRoster(db, actor, project), draft.candidate);
        if (candidate == null || !hasRosterGrant(db, actor, draft.project, candidate, true))
            return TaskAssignments.rejected("candidate-unavailable");
        int id;
        try (PreparedStatement insert = db.prepareStatement("INSERT INTO MainTaskDetails (FUNCTION_NAME,MODULE_NAME,RESPONSIBILITY,"
                + "MANAGER_NAME,TEAM_LEADER,DEVELOPER_NAME,START_DATE,END_DATE,REMARK,DESCRIPTION,STATUS) VALUES (?,?,?,?,?,?,?,?,?,?,'Pending')",
                Statement.RETURN_GENERATED_KEYS)) {
            String[] values = {project.getString("function"), draft.title, project.getString("responsibility"), candidate.manager,
                candidate.lead, candidate.name, draft.start, draft.due, draft.remark, draft.description};
            for (int index = 0; index < values.length; index++) insert.setString(index + 1, values[index]);
            if (insert.executeUpdate() != 1) throw new SQLException("SCM main task was not saved");
            try (ResultSet keys = insert.getGeneratedKeys()) {
                if (!keys.next() || keys.getInt(1) <= 0) throw new SQLException("SCM main-task ID is missing");
                id = keys.getInt(1);
            }
        }
        try (PreparedStatement link = db.prepareStatement("INSERT INTO scm_mobile_project_main_task (MAIN_TASK_ID,PROJECT_ID,COMPANY_CODE) VALUES (?,?,?)")) {
            link.setInt(1, id);
            link.setInt(2, draft.project);
            link.setString(3, actor.companyCode);
            link.executeUpdate();
        }
        try (PreparedStatement insert = db.prepareStatement("INSERT INTO scm_mobile_main_task_submission"
                + " (LOGIN_ID,COMPANY_CODE,REQUEST_KEY,REQUEST_HASH,MAIN_TASK_ID) VALUES (?,?,?,?,?)")) {
            insert.setInt(1, actor.id);
            insert.setString(2, actor.companyCode);
            insert.setBytes(3, draft.key);
            insert.setString(4, draft.fingerprint);
            insert.setInt(5, id);
            insert.executeUpdate();
        }
        return created(draft.project, id);
    }

    private static JSONObject receipt(Connection db, Accounts.Account actor, Draft draft) throws SQLException {
        String sql = "SELECT s.MAIN_TASK_ID,s.REQUEST_HASH,m.PROJECT_ID,t.SR_NO FROM scm_mobile_main_task_submission s"
            + " JOIN scm_mobile_project_main_task m ON m.MAIN_TASK_ID=s.MAIN_TASK_ID AND m.COMPANY_CODE=s.COMPANY_CODE"
            + " LEFT JOIN MainTaskDetails t ON t.SR_NO=m.MAIN_TASK_ID WHERE s.LOGIN_ID=? AND s.COMPANY_CODE=? AND s.REQUEST_KEY=?";
        try (PreparedStatement query = db.prepareStatement(sql)) {
            query.setInt(1, actor.id);
            query.setString(2, actor.companyCode);
            query.setBytes(3, draft.key);
            try (ResultSet rows = query.executeQuery()) {
                if (!rows.next()) return null;
                return draft.fingerprint.equals(rows.getString("REQUEST_HASH")) && draft.project == rows.getInt("PROJECT_ID") && rows.getInt("SR_NO") > 0
                    ? created(draft.project, rows.getInt("MAIN_TASK_ID")) : TaskAssignments.rejected("task-assignment-conflict");
            }
        }
    }

    private static JSONObject project(Connection db, Accounts.Account actor, int project) throws SQLException {
        if (TaskRoster.profileId(db, actor, actor.fullname) != actor.id) return null;
        JSONObject found = Projects.detail(db, actor, project);
        return found == null ? null : found.getJSONObject("item");
    }

    private static boolean matches(JSONObject input, JSONObject project) {
        return project.getString("function").equals(input.getString("function").trim())
            && project.getString("responsibility").equals(input.getString("responsibility").trim());
    }

    private static boolean hasRosterGrant(Connection db, Accounts.Account actor, int project, TaskRoster.Candidate candidate, boolean lock) throws SQLException {
        int lead = TaskRoster.profileId(db, actor, candidate.lead);
        int manager = TaskRoster.profileId(db, actor, candidate.manager);
        if ((lead == 0 && !candidate.lead.isEmpty()) || (manager == 0 && !candidate.manager.isEmpty())) return false;
        String sql = "SELECT g.ASSIGNEE_LOGIN_ID FROM scm_mobile_main_task_roster g"
            + " JOIN scm_mobile_account a ON a.LOGIN_ID=g.ASSIGNEE_LOGIN_ID AND a.COMPANY_CODE=g.COMPANY_CODE AND a.ENABLED=TRUE"
            + (lead > 0 ? " JOIN scm_mobile_account l ON l.LOGIN_ID=g.LEAD_LOGIN_ID AND l.COMPANY_CODE=g.COMPANY_CODE AND l.ENABLED=TRUE" : "")
            + (manager > 0 ? " JOIN scm_mobile_account m ON m.LOGIN_ID=g.MANAGER_LOGIN_ID AND m.COMPANY_CODE=g.COMPANY_CODE AND m.ENABLED=TRUE" : "")
            + " WHERE g.PROJECT_ID=? AND g.COMPANY_CODE=? AND g.ASSIGNEE_LOGIN_ID=? AND g.LEAD_LOGIN_ID=? AND g.MANAGER_LOGIN_ID=?"
            + (lock ? " FOR UPDATE" : "");
        try (PreparedStatement query = db.prepareStatement(sql)) {
            query.setInt(1, project);
            query.setString(2, actor.companyCode);
            query.setInt(3, candidate.id);
            query.setInt(4, lead);
            query.setInt(5, manager);
            try (ResultSet rows = query.executeQuery()) { return rows.next(); }
        }
    }

    private static boolean hasScope(Connection db, Accounts.Account actor, int project, boolean lock) throws SQLException {
        try (PreparedStatement query = db.prepareStatement("SELECT a.PROJECT_ID" + SCOPE + (lock ? " FOR UPDATE" : ""))) {
            bindProject(query, actor, project);
            try (ResultSet rows = query.executeQuery()) { return rows.next(); }
        }
    }

    private static void bindProject(PreparedStatement query, Accounts.Account actor, int project) throws SQLException {
        query.setInt(1, actor.id);
        query.setString(2, actor.companyCode);
        query.setInt(3, project);
    }

    private static JSONObject created(int project, int task) {
        return new JSONObject().put("kind", "main-task-created").put("projectId", project).put("taskId", task);
    }

    private static String value(ResultSet row, String field) throws SQLException {
        return HtmlUtils.htmlUnescape(TaskRoster.label(row, field));
    }

    static final class Draft {
        final JSONObject input;
        final int project;
        final String title, description, remark, start, due, candidate, fingerprint;
        final byte[] key;

        Draft(JSONObject input, LocalDate start, LocalDate due) {
            this.input = input;
            project = input.getInt("id");
            title = HtmlUtils.htmlEscape(input.getString("module").trim(), "UTF-8");
            description = HtmlUtils.htmlEscape(input.getString("description").trim(), "UTF-8");
            remark = HtmlUtils.htmlEscape(input.getString("remark").trim(), "UTF-8");
            this.start = TaskProgress.date(start.atStartOfDay());
            this.due = TaskProgress.date(due.atStartOfDay());
            candidate = input.getString("candidate");
            key = input.getString("requestKey").getBytes(StandardCharsets.US_ASCII);
            fingerprint = Secrets.tokenHash(new JSONArray().put(project).put(input.getString("function").trim())
                .put(input.getString("responsibility").trim()).put(title).put(description).put(remark)
                .put(this.start).put(this.due).put(candidate).toString());
        }
    }
}
