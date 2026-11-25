package com.velox.itsm.mobileauth;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.h2.jdbcx.JdbcDataSource;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.*;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class MobileStagingTest {
    private static final String BASE = "/SCM/mobile/v1/auth/";
    private static final String PASSWORD = "Local-fixture-only-28";

    private final AtomicLong now = new AtomicLong(System.currentTimeMillis());
    private final AtomicReference<String> smsCode = new AtomicReference<>();
    private AuthService service;
    private MockMvc mvc;

    @BeforeEach
    void setup() throws Exception {
        JdbcDataSource db = new JdbcDataSource();
        db.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        Secrets secrets = new Secrets(new byte[32]);
        String hash = secrets.passwordHash(PASSWORD);
        try (Connection connection = db.getConnection(); Statement sql = connection.createStatement()) {
            for (String name : List.of("schema.sql", "schema-projects.sql", "schema-tasks.sql", "schema-project-workspace.sql")) {
                ScriptUtils.executeSqlScript(connection, new FileSystemResource(Path.of("ops/mobile", name)));
            }
            sql.execute("CREATE TABLE LOGINMASTER (LOGINID INT PRIMARY KEY, USERNAME VARCHAR(128), FULL_NAME VARCHAR(128), "
                + "ROLE_TYPE VARCHAR(96), DESIGNATION VARCHAR(128), LOGIN_TYPE VARCHAR(12), EMAIL VARCHAR(254), PHONE VARCHAR(16), "
                + "COMPANY VARCHAR(128), LOCATION VARCHAR(128), BRANCH VARCHAR(128), DEPARTMENT VARCHAR(128), "
                + "SUB_DEPARTMENT VARCHAR(128), SIDEBAR_SCOPE VARCHAR(1000))");
            sql.execute("CREATE TABLE company_code_master (COMPANY_NAME VARCHAR(128), COMPANY_CODE VARCHAR(48))");
            sql.execute("INSERT INTO company_code_master VALUES ('Company A','QA-A'), ('Company B','QA-B')");
            sql.execute("INSERT INTO LOGINMASTER (LOGINID,USERNAME,FULL_NAME,ROLE_TYPE,LOGIN_TYPE,PHONE,COMPANY) VALUES "
                + "(1,'alex','Alex A','Developer','Non-AD','+12025550101','Company A'),"
                + "(2,'alex','Alex B','Developer','Non-AD','+12025550102','Company B'),"
                + "(3,'reviewer','Riya A','Head_Projects','Non-AD','+12025550103','Company A')");
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO scm_mobile_account (LOGIN_ID,COMPANY_CODE,ENABLED,PASSWORD_HASH,MFA_MODE) VALUES (?,?,TRUE,?,?)")) {
                for (int id : List.of(1, 2, 3)) {
                    insert.setInt(1, id);
                    insert.setString(2, id == 2 ? "QA-B" : "QA-A");
                    insert.setString(3, hash);
                    insert.setString(4, id == 3 ? "sms" : "off");
                    insert.executeUpdate();
                }
            }
            sql.execute("CREATE TABLE ProjectData (SR_NO INT PRIMARY KEY, PROJECTNAME VARCHAR(500), CUSTOMERNAME VARCHAR(500), "
                + "FUNCTION_NAME VARCHAR(500), RESPONSIBILITY VARCHAR(500), PRODUCTSUIT VARCHAR(500), PRODUCTTOOL VARCHAR(500), Task_ID VARCHAR(500))");
            sql.execute("CREATE TABLE DaywiseTask (SR_NO INT PRIMARY KEY, STATUS VARCHAR(100), CUSTOMERNAME VARCHAR(500), "
                + "PRODUCTSUIT VARCHAR(500), PRODUCTTOOL VARCHAR(500), DESCRIPTION VARCHAR(500), MODULE_NAME VARCHAR(500), "
                + "TEAM_LEADER VARCHAR(500), DEVELOPER_NAME VARCHAR(500), ASSIGNBY VARCHAR(500), START_DATE VARCHAR(32), "
                + "END_DATE VARCHAR(32), updateDate_Status VARCHAR(32), MANAGER_NAME VARCHAR(500), Task_ID VARCHAR(100), "
                + "PRIORITY VARCHAR(100), WEIGHTAGE VARCHAR(100), FUNCTION_NAME VARCHAR(500), RESPONSIBILITY VARCHAR(500), Assign_date VARCHAR(32))");
            for (int id = 1; id <= 32; id++) {
                sql.execute("INSERT INTO ProjectData (SR_NO,PROJECTNAME) VALUES (" + id + ",'Project A " + id + "')");
                sql.execute("INSERT INTO scm_mobile_project_access VALUES (1,'QA-A'," + id + ")");
                int task = 100 + id;
                sql.execute("INSERT INTO DaywiseTask (SR_NO,STATUS,MODULE_NAME,DEVELOPER_NAME,ASSIGNBY) VALUES ("
                    + task + ",'Pending','Task " + task + "','Alex A','Alex A')");
                sql.execute("INSERT INTO scm_mobile_task_access VALUES (1,'QA-A'," + task + ")");
                sql.execute("INSERT INTO scm_mobile_project_task VALUES (32,'QA-A'," + task + ")");
            }
            sql.execute("INSERT INTO ProjectData (SR_NO,PROJECTNAME) VALUES (55,'Company B project')");
            sql.execute("INSERT INTO scm_mobile_project_access VALUES (2,'QA-B',55),(1,'QA-B',55),(3,'QA-A',32)");
            sql.execute("INSERT INTO DaywiseTask (SR_NO,STATUS,MODULE_NAME,DEVELOPER_NAME,ASSIGNBY) VALUES "
                + "(200,'Pending','Company B task','Alex B','Alex B'),(201,'Completed','Finished task','Alex A','Riya A')");
            sql.execute("INSERT INTO scm_mobile_task_access VALUES (2,'QA-B',200),(1,'QA-B',200),(1,'QA-A',201)");
            sql.execute("INSERT INTO scm_mobile_project_task VALUES (55,'QA-B',200),(32,'QA-B',200)");
            sql.execute("CREATE TABLE TICKET (T_ID VARCHAR(500), T_REQUESTER VARCHAR(128), T_COMPANY VARCHAR(128), STATUS VARCHAR(100))");
            sql.execute("INSERT INTO TICKET VALUES ('A1','alex','Company A','New'),('B1','alex','Company B','Resolved')");
            sql.execute("CREATE TABLE TICKET_TRACKING (SR_NO INT PRIMARY KEY, T_ID VARCHAR(500), ACTIVITY_DATE VARCHAR(100), "
                + "STATUS VARCHAR(100), MESSAGE VARCHAR(500), TICKET_RAISED_NAME VARCHAR(128), TICKET_RAISED_NAME_COMPANY VARCHAR(128))");
            sql.execute("INSERT INTO TICKET_TRACKING VALUES (1,'A1','25-11-2026 12:00:00','New','Own activity','alex','Company A'),"
                + "(2,'B1','25-11-2026 13:00:00','Resolved','Other activity','alex','Company B')");
        }
        Accounts accounts = new Accounts(db, () -> { throw new AssertionError("Unexpected legacy write"); });
        service = new AuthService(accounts, secrets, (company, name, password) -> false,
            (channel, destination, code) -> smsCode.set(code), now::get, null);
        mvc = MockMvcBuilders.standaloneSetup(new AuthController(service), new MobileReadinessController(accounts)).build();
    }

    @AfterEach
    void close() {
        if (service != null) service.close();
    }

    @Test
    void tenantReadsAndExclusivePagination() throws Exception {
        String a = signIn("QA-A", "alex", 200).getString("sessionToken");
        String b = signIn("QA-B", "alex", 200).getString("sessionToken");
        assertEquals("QA-A", getJson("session", a, 200).getJSONObject("identity").getString("companyCode"));
        assertEquals("QA-B", getJson("session", b, 200).getJSONObject("identity").getString("companyCode"));
        assertEquals("project-not-found", send("projects/detail", "{\"id\":55}", a, 404).getString("reason"));
        assertEquals("project-not-found", send("projects/tasks", "{\"id\":55}", a, 404).getString("reason"));
        assertEquals("project-not-found", send("projects/detail", "{\"id\":32}", b, 404).getString("reason"));
        assertEquals(55, send("projects/detail", "{\"id\":55}", b, 200).getJSONObject("item").getInt("id"));
        assertEquals(List.of(200), ids(send("projects/tasks", "{\"id\":55}", b, 200)));
        assertEquals(List.of(201), ids(send("tasks/completed", "{}", a, 200)));
        assertEquals(30, ids(send("tasks/assigned-by-me", "{}", a, 200)).size());
        assertPagePair("projects/list", a, new JSONObject(), 32, 1);
        assertPagePair("tasks/assigned-to-me", a, new JSONObject(), 132, 101);
        assertPagePair("projects/tasks", a, new JSONObject().put("id", 32), 132, 101);
        assertEquals(32, send("projects/tasks", "{\"id\":32}", a, 200).getInt("projectId"));
        assertEquals("profile", getJson("profile", a, 200).getString("kind"));
        assertEquals("A1", getJson("workspace", a, 200).getJSONArray("activity").getJSONObject(0).getString("incidentId"));
        assertEquals("B1", getJson("workspace", b, 200).getJSONArray("activity").getJSONObject(0).getString("incidentId"));
    }

    @Test
    void proofCapabilityLogoutAndExpiry() throws Exception {
        JSONObject challenge = signIn("QA-A", "reviewer", 202);
        assertEquals("sms", challenge.getString("method"));
        String challengeId = challenge.getString("challengeId");
        assertFalse(challenge.has("sessionToken"));
        getJson("session", challengeId, 401);
        String invalid = "000000".equals(smsCode.get()) ? "000001" : "000000";
        JSONObject proof = new JSONObject().put("challengeId", challengeId).put("code", invalid);
        assertEquals("invalid-code", send("challenge/verify", proof.toString(), null, 400).getString("reason"));
        JSONObject replacement = send("challenge/resend", new JSONObject().put("challengeId", challengeId).toString(), null, 202);
        assertFalse(replacement.getBoolean("canResend"));
        proof.put("code", smsCode.get());
        assertEquals("expired", send("challenge/verify", proof.toString(), null, 410).getString("reason"));
        proof.put("challengeId", replacement.getString("challengeId"));
        JSONObject verified = send("challenge/verify", proof.toString(), null, 200);
        String token = verified.getString("sessionToken");
        JSONArray capabilities = verified.getJSONObject("identity").getJSONArray("capabilities");
        assertEquals("[\"projects.read\"]", capabilities.toString());
        assertEquals("forbidden", send("tasks/assigned-to-me", "{}", token, 403).getString("reason"));
        send("projects/detail", "{\"id\":32}", token, 200);
        send("sign-out", "{}", token, 204);
        getJson("session", token, 401);
        send("sign-out", "{}", token, 401);
        JSONObject login = signIn("QA-A", "alex", 200);
        now.set(login.getLong("expiresAt") + 1);
        getJson("session", login.getString("sessionToken"), 401);
    }

    @Test
    void secureTransportAndFirstDeliveryRouteBoundary() throws Exception {
        var cleartext = post(BASE + "sign-in").contextPath("/SCM").contentType("application/json").content("{}");
        assertEquals(403, mvc.perform(cleartext).andReturn().getResponse().getStatus());
        var write = post(BASE + "tasks/complete").contextPath("/SCM").secure(true).contentType("application/json").content("{}");
        var unavailable = mvc.perform(write).andReturn().getResponse();
        assertEquals(404, unavailable.getStatus());
        assertEquals("route-not-found", new JSONObject(unavailable.getContentAsString()).getString("reason"));
        MvcResult health = mvc.perform(get("/SCM/mobile/v1/health").contextPath("/SCM")).andReturn();
        assertEquals(200, health.getResponse().getStatus());
        assertEquals("up", new JSONObject(health.getResponse().getContentAsString()).getString("status"));
    }

    private void assertPagePair(String route, String token, JSONObject input, int highest, int lowest) throws Exception {
        JSONObject first = send(route, input.toString(), token, 200);
        List<Integer> firstIds = ids(first);
        assertEquals(30, firstIds.size());
        assertEquals(highest, firstIds.get(0).intValue());
        int cursor = first.getInt("next");
        assertEquals(firstIds.get(29).intValue(), cursor);
        JSONObject last = send(route, input.put("before", cursor).toString(), token, 200);
        assertEquals(List.of(lowest + 1, lowest), ids(last));
        assertTrue(last.isNull("next"));
        assertTrue(Collections.disjoint(firstIds, ids(last)));
    }

    private List<Integer> ids(JSONObject page) {
        JSONArray rows = page.getJSONArray("items");
        List<Integer> result = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) result.add(rows.getJSONObject(i).getInt("id"));
        return result;
    }

    private JSONObject signIn(String company, String username, int status) throws Exception {
        return send("sign-in", new JSONObject().put("companyCode", company).put("username", username)
            .put("password", PASSWORD).toString(), null, status);
    }

    private JSONObject send(String route, String body, String token, int status) throws Exception {
        return request(post(BASE + route).contentType("application/json").content(body), token, status);
    }

    private JSONObject getJson(String route, String token, int status) throws Exception {
        return request(get(BASE + route), token, status);
    }

    private JSONObject request(MockHttpServletRequestBuilder request, String token, int status) throws Exception {
        if (token != null) request.header("Authorization", "Bearer " + token);
        var response = mvc.perform(request.contextPath("/SCM").secure(true)).andReturn().getResponse();
        String body = response.getContentAsString();
        assertEquals(status, response.getStatus(), body);
        assertEquals("no-store", response.getHeader("Cache-Control"));
        return body.isEmpty() ? null : new JSONObject(body);
    }
}
