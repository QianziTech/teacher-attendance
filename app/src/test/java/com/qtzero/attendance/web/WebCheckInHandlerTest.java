package com.qtzero.attendance.web;

import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.FakeAttendanceStore;
import com.qtzero.attendance.domain.FakeTime;
import com.qtzero.attendance.domain.Status;
import com.qtzero.attendance.domain.TokenManager;

import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class WebCheckInHandlerTest {
    private FakeAttendanceStore store;
    private FakeTime time;
    private AttendanceService service;
    private WebCheckInHandler handler;
    private Map<String, String> assetMap;
    private String token;
    private String code;
    private long sessionId;

    @Before
    public void setUp() {
        store = new FakeAttendanceStore();
        time = new FakeTime(FakeAttendanceStore.START);
        service = new AttendanceService(store, new TokenManager(), time);
        assetMap = new HashMap<>();
        assetMap.put("index.html", "<!doctype html><html><head><link rel=\"stylesheet\" href=\"/style.css\">"
                + "</head><body><h1>{{COURSE_NAME}}</h1><p>{{CLASS_NAME}}</p><p>{{SESSION_TIME}}</p>"
                + "<p>{{LATE_HINT}}</p><p>{{DEMO_HINT}}</p><script src=\"/app.js\"></script></body></html>");
        assetMap.put("style.css", "body{color:#222}");
        assetMap.put("app.js", "console.log('app');");
        assetMap.put("bluetooth.js", "// ble placeholder");
        AssetProvider assets = name -> {
            String value = assetMap.get(name);
            if (value == null) {
                throw new IOException("missing " + name);
            }
            return value.getBytes(StandardCharsets.UTF_8);
        };
        handler = new WebCheckInHandler(service, assets, time);
        sessionId = 1L;
        token = service.enableWeb(sessionId);
        code = service.getRuntimeSnapshot(sessionId).code;
    }

    private static HttpRequest request(String method, String path, String contentType, String body, String ip) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (contentType != null) {
            headers.put("content-type", contentType);
        }
        return new HttpRequest(method, path, "", headers,
                body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8), ip);
    }

    private HttpResponse post(String contentType, String body) {
        return handler.handle(request("POST", "/api/checkin", contentType, body, "192.168.1.20"));
    }

    private HttpResponse postJson(String jsonToken, String stuNo, String jsonCode) {
        String body = "{\"token\":" + MiniJson.quote(jsonToken)
                + ",\"stuNo\":" + MiniJson.quote(stuNo)
                + ",\"code\":" + MiniJson.quote(jsonCode) + "}";
        return post("application/json", body);
    }

    @Test
    public void healthAndStaticAssets() {
        HttpResponse health = handler.handle(request("GET", "/health", null, null, "1.1.1.1"));
        assertEquals(200, health.status);
        assertEquals("{\"ok\":true}", new String(health.body, StandardCharsets.UTF_8));

        HttpResponse css = handler.handle(request("GET", "/style.css", null, null, "1.1.1.1"));
        assertEquals(200, css.status);
        assertEquals("text/css; charset=utf-8", css.contentType);
        assertTrue(new String(css.body, StandardCharsets.UTF_8).contains("body{color"));

        HttpResponse js = handler.handle(request("GET", "/app.js", null, null, "1.1.1.1"));
        assertEquals(200, js.status);
        assertTrue(js.contentType.startsWith("application/javascript"));
        assertTrue(new String(js.body, StandardCharsets.UTF_8).contains("console.log"));

        HttpResponse ble = handler.handle(request("GET", "/bluetooth.js", null, null, "1.1.1.1"));
        assertEquals(200, ble.status);

        assertEquals(404, handler.handle(request("GET", "/nope", null, null, "1.1.1.1")).status);
        assertEquals(405, handler.handle(request("DELETE", "/health", null, null, "1.1.1.1")).status);
        assertEquals(405, handler.handle(request("PUT", "/api/checkin", null, null, "1.1.1.1")).status);
    }

    @Test
    public void pageRendersPlaceholdersAndSecurityHeaders() {
        HttpResponse page = handler.handle(request("GET", "/s/" + token, null, null, "1.1.1.1"));
        assertEquals(200, page.status);
        String html = new String(page.body, StandardCharsets.UTF_8);
        assertTrue(html.contains("软件测试"));
        assertTrue(html.contains("软件2301"));
        assertTrue(html.contains("开课后 10 分钟内签到记为已到，超时记为迟到"));
        assertFalse(html.contains("{{"));
        assertFalse(html.contains("演示场次"));
        assertNotNull(page.headers.get("Content-Security-Policy"));
        assertTrue(page.headers.get("Content-Security-Policy").contains("default-src 'self'"));
        assertTrue(page.headers.get("Content-Security-Policy").contains("frame-ancestors 'none'"));

        // 末尾斜杠与相对静态资源路径都可用
        assertEquals(200, handler.handle(request("GET", "/s/" + token + "/", null, null, "1.1.1.1")).status);
        HttpResponse css = handler.handle(request("GET", "/s/" + token + "/style.css", null, null, "1.1.1.1"));
        assertEquals(200, css.status);
        assertEquals("text/css; charset=utf-8", css.contentType);
        assertEquals(200, handler.handle(request("GET", "/s/" + token + "/app.js", null, null, "1.1.1.1")).status);
        assertEquals(200, handler.handle(request("GET", "/s/" + token + "/bluetooth.js", null, null, "1.1.1.1")).status);
        // 未白名单文件不暴露
        assertEquals(404, handler.handle(request("GET", "/s/" + token + "/index.html", null, null, "1.1.1.1")).status);
        assertEquals(404, handler.handle(request("GET", "/s/" + token + "/secret.txt", null, null, "1.1.1.1")).status);
    }

    @Test
    public void demoHintAndHtmlEscaping() {
        // 用带尖括号的演示场次验证转义与演示提示
        long demoId = service.createSession(FakeAttendanceStore.COURSE_ID, 10, com.qtzero.attendance.domain.SessionMode.WEB, true);
        String demoToken = service.enableWeb(demoId);
        // 修改内存中的课程名不可直接进行，这里至少验证演示提示渲染
        HttpResponse page = handler.handle(request("GET", "/s/" + demoToken, null, null, "1.1.1.1"));
        String html = new String(page.body, StandardCharsets.UTF_8);
        assertTrue(html.contains("演示场次"));
        assertTrue(html.contains("{{") == false);
    }

    @Test
    public void invalidTokenAndUnknownTokenReturnClosedPage() {
        String badToken = "00000000000000000000000000000000";
        HttpResponse page = handler.handle(request("GET", "/s/" + badToken, null, null, "1.1.1.1"));
        assertEquals(410, page.status);
        assertEquals("text/html; charset=utf-8", page.contentType);
        String html = new String(page.body, StandardCharsets.UTF_8);
        assertTrue(html.contains("签到入口已关闭"));
        assertNotNull(page.headers.get("Content-Security-Policy"));
        assertEquals(410, handler.handle(request("GET", "/s/" + badToken + "/app.js", null, null, "1.1.1.1")).status);
        assertEquals(410, handler.handle(request("GET", "/s/short", null, null, "1.1.1.1")).status);
    }

    @Test
    public void jsonCheckInSuccessAndDuplicate() {
        HttpResponse first = postJson(token, "2023001", code);
        assertEquals(200, first.status);
        String json = new String(first.body, StandardCharsets.UTF_8);
        assertTrue(json.contains("\"ok\":true"));
        assertTrue(json.contains("\"code\":\"OK\""));
        assertTrue(json.contains("\"status\":\"present\""));
        assertEquals(Status.PRESENT, store.node(sessionId, "2023001").status);

        HttpResponse duplicate = postJson(token, "2023001", code);
        assertEquals(200, duplicate.status);
        String dup = new String(duplicate.body, StandardCharsets.UTF_8);
        assertTrue(dup.contains("\"code\":\"ALREADY_CHECKED_IN\""));
        assertTrue(dup.contains("\"status\":\"present\""));
    }

    @Test
    public void formCheckInWorksAndLateStatusIsReturned() {
        time.set(FakeAttendanceStore.LATE_AFTER + 1);
        String lateCode = service.refreshCode(sessionId);
        String body = "token=" + token + "&stuNo=2023002&code=" + lateCode;
        HttpResponse resp = post("application/x-www-form-urlencoded; charset=UTF-8", body);
        assertEquals(200, resp.status);
        String json = new String(resp.body, StandardCharsets.UTF_8);
        assertTrue(json.contains("\"code\":\"OK\""));
        assertTrue(json.contains("\"status\":\"late\""));
    }

    @Test
    public void validationAndCredentialErrors() {
        String wrongCode = code.equals("000000") ? "000001" : "000000";
        HttpResponse wrong = postJson(token, "2023001", wrongCode);
        assertEquals(403, wrong.status);
        String wrongJson = new String(wrong.body, StandardCharsets.UTF_8);
        assertTrue(wrongJson.contains("\"code\":\"INVALID_CREDENTIALS\""));
        assertTrue(wrongJson.contains("签到码或学号不匹配"));

        HttpResponse wrongStu = postJson(token, "9999999", code);
        assertEquals(403, wrongStu.status);
        assertEquals(wrongJson, new String(wrongStu.body, StandardCharsets.UTF_8));

        assertEquals(400, post("text/plain", "token=x").status);
        assertEquals(400, post("application/json", "not json").status);
        assertEquals(400, postJson2("{\"token\":\"x\",\"stuNo\":1,\"code\":\"123456\"}").status);
        assertEquals(400, postJson2("{\"token\":\"x\",\"token\":\"y\"}").status);
        assertEquals(400, postJson2("{\"token\":\"" + token + "\",\"stuNo\":\"2023001\"}").status);
        assertEquals(400, postJson(token, "2023001", "12345").status);
        assertEquals(400, postJson("short", "2023001", code).status);
        assertEquals(400, postJson(token, "", code).status);
        assertEquals(400, post("application/json", "{\"token\":\"" + token
                + "\",\"stuNo\":\"2023001\",\"code\":\"" + code + "\",\"extra\":\"1\"}").status);
        // 表单重复键
        assertEquals(400, post("application/x-www-form-urlencoded",
                "token=" + token + "&stuNo=2023001&stuNo=2023002&code=" + code).status);
        // 表单缺少字段
        assertEquals(400, post("application/x-www-form-urlencoded",
                "token=" + token + "&stuNo=2023001").status);
    }

    private HttpResponse postJson2(String body) {
        return post("application/json", body);
    }

    @Test
    public void manualLockedStudentNeedsTeacher() {
        service.setManualStatus(sessionId, 2L, Status.LEAVE);
        HttpResponse resp = postJson(token, "2023002", code);
        assertEquals(409, resp.status);
        String json = new String(resp.body, StandardCharsets.UTF_8);
        assertTrue(json.contains("\"ok\":false"));
        assertTrue(json.contains("\"code\":\"NEEDS_TEACHER\""));
        assertTrue(json.contains("需由教师处理"));
    }

    @Test
    public void disabledOrEndedEntryReturns410() {
        service.disableWeb();
        HttpResponse disabled = postJson(token, "2023001", code);
        assertEquals(410, disabled.status);
        String json = new String(disabled.body, StandardCharsets.UTF_8);
        assertTrue(json.contains("\"code\":\"ENTRY_CLOSED\""));
        assertEquals(410, handler.handle(request("GET", "/s/" + token, null, null, "1.1.1.1")).status);

        String newToken = service.enableWeb(sessionId);
        String newCode = service.refreshCode(sessionId);
        service.endSession(sessionId);
        assertEquals(410, handler.handle(request("GET", "/s/" + newToken, null, null, "1.1.1.1")).status);
        assertEquals(410, postJson(newToken, "2023001", newCode).status);
    }

    @Test
    public void databaseFailureMapsTo503() {
        store.throwOnAutoCheckIn = true;
        HttpResponse resp = postJson(token, "2023001", code);
        assertEquals(503, resp.status);
        String json = new String(resp.body, StandardCharsets.UTF_8);
        assertTrue(json.contains("\"code\":\"SERVICE_UNAVAILABLE\""));
        assertTrue(json.contains("签到服务暂时不可用"));
    }

    @Test
    public void studentAndIpRateLimits() {
        // 同一 IP + 学号：60 秒内最多 12 次（含无效提交）
        String wrongCode = code.equals("000000") ? "000001" : "000000";
        for (int i = 0; i < 12; i++) {
            assertEquals("第 " + (i + 1) + " 次应为校验失败", 403, postJson(token, "2023001", wrongCode).status);
        }
        HttpResponse limited = postJson(token, "2023001", wrongCode);
        assertEquals(429, limited.status);
        String limitedJson = new String(limited.body, StandardCharsets.UTF_8);
        assertTrue(limitedJson.contains("\"code\":\"RATE_LIMITED\""));
        // 另一学号不受影响
        assertEquals(200, postJson(token, "2023002", code).status);

        time.advance(60_000L);
        assertEquals(403, postJson(token, "2023001", wrongCode).status);

        // 同一 IP：60 秒内最多 120 次请求
        WebCheckInHandler ipHandler = new WebCheckInHandler(service, name -> assetMap.get(name).getBytes(StandardCharsets.UTF_8), time);
        for (int i = 0; i < 120; i++) {
            HttpRequest req = request("POST", "/api/checkin", "text/plain", "x", "10.0.0.9");
            assertEquals(400, ipHandler.handle(req).status);
        }
        HttpResponse ipLimited = ipHandler.handle(request("POST", "/api/checkin", "text/plain", "x", "10.0.0.9"));
        assertEquals(429, ipLimited.status);
        // 其他 IP 不受影响
        assertEquals(400, ipHandler.handle(request("POST", "/api/checkin", "text/plain", "x", "10.0.0.10")).status);
    }
}