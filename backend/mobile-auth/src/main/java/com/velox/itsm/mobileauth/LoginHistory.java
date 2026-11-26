package com.velox.itsm.mobileauth;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.json.JSONArray;
import org.json.JSONObject;

final class LoginHistory {
    private static final int PAGE_SIZE = 30;

    private LoginHistory() {}

    static boolean valid(JSONObject input) {
        return input.length() == 0 || (input.length() == 1 && AssignedTasks.validId(input.opt("before")));
    }

    static boolean record(Connection db, Accounts.Account account, long at) throws SQLException {
        try (PreparedStatement write = db.prepareStatement("INSERT INTO scm_mobile_login_event (LOGIN_ID,COMPANY_CODE,SIGNED_IN_AT,EVENT_SOURCE)"
                + " SELECT LOGIN_ID,COMPANY_CODE,?,'mobile' FROM scm_mobile_account"
                + " WHERE LOGIN_ID=? AND COMPANY_CODE=? AND REVISION=? AND ENABLED=TRUE")) {
            write.setLong(1, at);
            write.setInt(2, account.id);
            write.setString(3, account.companyCode);
            write.setLong(4, account.revision);
            return write.executeUpdate() == 1;
        }
    }

    static JSONObject self(Connection db, Accounts.Account account, int before) throws SQLException {
        String sql = "SELECT EVENT_ID,SIGNED_IN_AT,EVENT_SOURCE FROM scm_mobile_login_event WHERE LOGIN_ID=? AND COMPANY_CODE=?"
            + (before == 0 ? "" : " AND EVENT_ID<?") + " ORDER BY EVENT_ID DESC LIMIT " + (PAGE_SIZE + 1);
        try (PreparedStatement query = db.prepareStatement(sql)) {
            query.setInt(1, account.id);
            query.setString(2, account.companyCode);
            if (before != 0) query.setInt(3, before);
            try (ResultSet rows = query.executeQuery()) {
                JSONArray items = new JSONArray();
                int last = 0;
                while (items.length() < PAGE_SIZE && rows.next()) {
                    last = rows.getInt("EVENT_ID");
                    String source = rows.getString("EVENT_SOURCE");
                    if (!("mobile".equals(source) || "web".equals(source))) source = "unspecified";
                    items.put(new JSONObject().put("id", last).put("at", rows.getLong("SIGNED_IN_AT")).put("source", source));
                }
                return new JSONObject().put("kind", "login-history").put("accountId", JSONObject.NULL).put("items", items)
                    .put("next", items.length() == PAGE_SIZE && rows.next() ? last : JSONObject.NULL);
            }
        }
    }
}
