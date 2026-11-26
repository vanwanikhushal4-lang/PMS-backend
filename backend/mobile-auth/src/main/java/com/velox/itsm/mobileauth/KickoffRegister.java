package com.velox.itsm.mobileauth;

import com.itextpdf.text.Document;
import com.itextpdf.text.DocumentException;
import com.itextpdf.text.PageSize;
import com.itextpdf.text.Paragraph;
import com.itextpdf.text.pdf.PdfPTable;
import com.itextpdf.text.pdf.PdfWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.json.JSONArray;
import org.json.JSONObject;

final class KickoffRegister {
    private static final int PAGE_SIZE = 30;
    static final int EXPORT_LIMIT = 500;
    private static final String FROM =
        " FROM scm_mobile_project_access a JOIN ProjectData p ON p.SR_NO=a.PROJECT_ID"
        + " JOIN scm_mobile_project_record k ON k.PROJECT_ID=a.PROJECT_ID AND k.COMPANY_CODE=a.COMPANY_CODE AND k.RECORD_KIND='kickoff'"
        + " JOIN ProjectKickOfMeeting d ON d.SR_NO=k.RECORD_ID"
        + " WHERE a.LOGIN_ID=? AND a.COMPANY_CODE=? AND LOWER(TRIM(d.Status))='meeting scheduled'"
        + " AND EXISTS (SELECT 1 FROM scm_mobile_purchase_order_access g JOIN PurchaseOrder po ON po.SR_NO=g.PURCHASE_ORDER_ID"
        + " WHERE g.LOGIN_ID=a.LOGIN_ID AND g.COMPANY_CODE=a.COMPANY_CODE AND g.PROJECT_ID=a.PROJECT_ID AND po.vlx_id=d.Po_Number)"
        + " AND EXISTS (SELECT 1 FROM scm_mobile_project_record r JOIN UnderstandingDocument u ON u.SR_NO=r.RECORD_ID"
        + " WHERE r.PROJECT_ID=a.PROJECT_ID AND r.COMPANY_CODE=a.COMPANY_CODE AND r.RECORD_KIND='understanding'"
        + " AND u.ud_id=d.UD_number AND u.POnumber=d.Po_Number)";
    private static final String[] COLUMNS = {"Meeting", "Project", "Scheduled for", "Format", "Purchase order", "Understanding document"};
    private static final String[] KEYS = {"reference", "projectName", "date", "format", "purchaseOrder", "understanding"};

    private KickoffRegister() {}

    static boolean valid(JSONObject input, boolean export) {
        if (export && !("pdf".equals(input.opt("format")) || "xlsx".equals(input.opt("format")))) return false;
        for (String key : input.keySet()) {
            if (export && "format".equals(key)) continue;
            if ("query".equals(key) && input.opt(key) instanceof String && input.getString(key).length() <= 120) continue;
            if (!export && "before".equals(key) && AssignedTasks.validId(input.opt(key))) continue;
            return false;
        }
        return true;
    }

    static JSONObject page(Connection db, Accounts.Account account, JSONObject input) throws SQLException {
        JSONArray items = rows(db, account, input, PAGE_SIZE + 1);
        boolean more = items.length() > PAGE_SIZE;
        if (more) items.remove(PAGE_SIZE);
        return new JSONObject().put("kind", "kickoff-register").put("items", items)
            .put("next", more ? items.getJSONObject(PAGE_SIZE - 1).getInt("id") : JSONObject.NULL);
    }

    static JSONArray exportRows(Connection db, Accounts.Account account, JSONObject input) throws SQLException {
        return rows(db, account, input, EXPORT_LIMIT + 1);
    }

    private static JSONArray rows(Connection db, Accounts.Account account, JSONObject input, int limit) throws SQLException {
        int before = input.optInt("before");
        String term = input.optString("query").trim().toLowerCase(Locale.ROOT);
        String sql = ProjectRecords.columns(ProjectRecords.Kind.KICKOFF) + ", a.PROJECT_ID,p.PROJECTNAME,d.Po_Number,d.UD_number" + FROM
            + (before > 0 ? " AND d.SR_NO<?" : "")
            + (term.isEmpty() ? "" : " AND (LOWER(CONCAT('M-',d.SR_NO)) LIKE ? ESCAPE '!' OR LOWER(p.PROJECTNAME) LIKE ? ESCAPE '!'"
                + " OR LOWER(d.Po_Number) LIKE ? ESCAPE '!' OR LOWER(d.UD_number) LIKE ? ESCAPE '!')")
            + " ORDER BY d.SR_NO DESC LIMIT " + limit;
        try (PreparedStatement query = db.prepareStatement(sql)) {
            query.setInt(1, account.id);
            query.setString(2, account.companyCode);
            int position = 3;
            if (before > 0) query.setInt(position++, before);
            if (!term.isEmpty()) {
                String pattern = "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
                for (int i = 0; i < 4; i++) query.setString(position++, pattern);
            }
            try (ResultSet result = query.executeQuery()) {
                JSONArray rows = new JSONArray();
                while (result.next()) rows.put(ProjectRecords.summary(result).put("status", "Meeting Scheduled")
                    .put("projectId", result.getInt("PROJECT_ID")).put("projectName", ProjectRecords.text(result, "PROJECTNAME"))
                    .put("purchaseOrder", ProjectRecords.text(result, "Po_Number"))
                    .put("understanding", ProjectRecords.text(result, "UD_number")));
                return rows;
            }
        }
    }

    static ProjectAttachments.Download export(JSONArray rows, String format) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if ("pdf".equals(format)) pdf(rows, output);
        else workbook(rows, output);
        byte[] bytes = output.toByteArray();
        return new ProjectAttachments.Download("scheduled-kickoffs." + format, bytes.length, new ByteArrayInputStream(bytes));
    }

    private static void pdf(JSONArray rows, ByteArrayOutputStream output) throws IOException {
        Document document = new Document(PageSize.A4.rotate());
        try {
            PdfWriter.getInstance(document, output);
            document.open();
            document.add(new Paragraph("Scheduled kickoffs"));
            PdfPTable table = new PdfPTable(new float[]{1, 3, 2, 2, 2, 2});
            table.setWidthPercentage(100);
            table.setSpacingBefore(12);
            for (String heading : COLUMNS) table.addCell(heading);
            table.setHeaderRows(1);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                for (String key : KEYS) table.addCell(row.getString(key));
            }
            if (rows.length() == 0) document.add(new Paragraph("No scheduled kickoffs match this view."));
            else document.add(table);
        } catch (DocumentException failure) {
            throw new IOException("Unable to render the kickoff PDF", failure);
        } finally { document.close(); }
    }

    private static void workbook(JSONArray rows, ByteArrayOutputStream output) throws IOException {
        XSSFWorkbook book = new XSSFWorkbook();
        try {
            XSSFSheet sheet = book.createSheet("Scheduled kickoffs");
            XSSFRow header = sheet.createRow(0);
            for (int i = 0; i < COLUMNS.length; i++) {
                header.createCell(i).setCellValue(COLUMNS[i]);
                sheet.setColumnWidth(i, (i == 1 ? 36 : 23) * 256);
            }
            sheet.createFreezePane(0, 1);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject meeting = rows.getJSONObject(i);
                XSSFRow row = sheet.createRow(i + 1);
                for (int col = 0; col < KEYS.length; col++) row.createCell(col).setCellValue(meeting.getString(KEYS[col]));
            }
            book.write(output);
        } finally { book.getPackage().revert(); }
    }
}
