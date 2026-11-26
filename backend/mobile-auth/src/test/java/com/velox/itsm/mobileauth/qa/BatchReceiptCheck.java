package com.velox.itsm.mobileauth.qa;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.h2.api.Trigger;
import org.json.JSONArray;

/** Verify the SQL transaction has matching pending delivery intents before committing a batch receipt. */
public final class BatchReceiptCheck implements Trigger {
    @Override public void fire(Connection db, Object[] oldRow, Object[] receipt) throws SQLException {
        JSONArray tasks = new JSONArray((String) receipt[5]);
        try (PreparedStatement query = db.prepareStatement("SELECT TASK_ID,ASSIGNEE_LOGIN_ID,DELIVERY_STATE,TASK_TITLE"
                + " FROM scm_mobile_task_assignment_outbox WHERE ACTOR_LOGIN_ID=? AND COMPANY_CODE=? AND REQUEST_KEY=? ORDER BY EVENT_ID")) {
            query.setInt(1, (Integer) receipt[0]);
            query.setString(2, (String) receipt[1]);
            query.setBytes(3, (byte[]) receipt[2]);
            try (ResultSet rows = query.executeQuery()) {
                for (int index = 0; index < tasks.length(); index++) {
                    if (!rows.next() || rows.getInt("TASK_ID") != tasks.getInt(index) || rows.getInt("ASSIGNEE_LOGIN_ID") <= 0
                            || !"pending".equals(rows.getString("DELIVERY_STATE")) || rows.getString("TASK_TITLE").isEmpty()) {
                        throw new SQLException("Batch receipt requires a matching pending delivery event for each task");
                    }
                }
                if (rows.next()) throw new SQLException("Batch receipt has duplicate delivery events");
            }
        }
    }
}
