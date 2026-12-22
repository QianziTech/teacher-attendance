package com.qtzero.attendance.web;

import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.FakeAttendanceStore;
import com.qtzero.attendance.domain.FakeTime;
import com.qtzero.attendance.domain.Status;
import com.qtzero.attendance.domain.TokenManager;

import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 路线 B 端到端测试：真实 socket + LocalWebServer + WebCheckInHandler + 内存存储。
 */
public class WebEntryManagerTest {
    private FakeAttendanceStore store;
    private FakeTime time;
    private AttendanceService service;
    private Map<String, String> assets;
    private WebEntryManager manager;

    @Before
    public void setUp() {
        store = new FakeAttendanceStore();
        time = new FakeTime(FakeAttendanceStore.START);
        service = new AttendanceService(store, new TokenManager(), time);
        assets = new HashMap<>();
        assets.put("index.html", "<!doctype html><html><body><h1>{{COURSE_NAME}}</h1><p>{{CLASS_NAME}}</p>"
                + "<p>{{SESSION_TIME}}</p><p>{{LATE_HINT}}</p><span>{{DEMO_HINT}}</span>"
                + "<script src=\"/bluetooth.js\"></script><script src=\"/app.js\"></script></body></html>");
        assets.put("style.css", "body{font-family:sans-serif}");
        assets.put("app.js", "console.log('web checkin');");
        assets.put("bluetooth.js", "// placeholder");
        AssetProvider assetProvider = name -> {
            String s = assets.get(name);
            if (s == null) {
                throw new IOException("missing " + name);
            }
            return s.getBytes(StandardCharsets.UTF_8);
        };
        manager = new WebEntryManager(service, assetProvider, time);
    }

    private static String sendRaw(int port, String raw) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 3000);
            socket.setSoTimeout(5000);
            OutputStream out = socket.getOutputStream();
            out.write(raw.getBytes(StandardCharsets.UTF_8));
            out.flush();
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int n;
            while ((n = in.read(chunk)) >= 0) {
                buf.write(chunk, 0, n);
            }
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String get(int port, String path) throws IOException {
        return sendRaw(port, "GET " + path + " HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n");
    }

    private static String postJson(int port, String path, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String head = "POST " + path + " HTTP/1.1\r\nHost: 127.0.0.1\r\n"
                + "Content-Type: application/json\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Connection: close\r\n\r\n";
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 3000);
            socket.setSoTimeout(5000);
            OutputStream out = socket.getOutputStream();
            out.write(head.getBytes(StandardCharsets.ISO_8859_1));
            out.write(bytes);
            out.flush();
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int n;
            while ((n = in.read(chunk)) >= 0) {
                buf.write(chunk, 0, n);
            }
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String bodyOf(String response) {
        int idx = response.indexOf("\r\n\r\n");
        return idx < 0 ? "" : response.substring(idx + 4);
    }

    private static String joinJson(String token, String stuNo, String code) {
        return "{\"token\":" + MiniJson.quote(token) + ",\"stuNo\":" + MiniJson.quote(stuNo)
                + ",\"code\":" + MiniJson.quote(code) + "}";
    }

    @Test
    public void fullHttpFlowAndStopInvalidatesToken() throws Exception {
        WebStartResult started = manager.start(1L, 0);
        assertTrue(started.message, started.success);
        assertTrue(manager.isRunning());
        int port = started.port;
        assertTrue(port > 0);
        assertEquals(1L, manager.getSessionId());
        assertTrue(started.token.matches("[0-9a-f]{32}"));
        assertNotNull(started.localUrl);
        assertTrue(started.localUrl.endsWith("/s/" + started.token));
        assertEquals(port, manager.getPort());
        assertEquals(started.token, service.enableWeb(1L));

        // 重复 start 返回同一运行实例
        WebStartResult again = manager.start(1L, 0);
        assertTrue(again.success);
        assertEquals(port, again.port);
        assertEquals(started.token, again.token);

        String health = get(port, "/health");
        assertTrue(health.startsWith("HTTP/1.1 200 OK"));
        assertTrue(bodyOf(health).contains("\"ok\":true"));

        String page = get(port, "/s/" + started.token);
        assertTrue(page.startsWith("HTTP/1.1 200 OK"));
        assertTrue(page.contains("Content-Security-Policy: default-src 'self'"));
        assertTrue(bodyOf(page).contains("软件测试"));
        assertTrue(bodyOf(page).contains("软件2301"));
        assertFalse(bodyOf(page).contains("{{"));

        String css = get(port, "/style.css");
        assertTrue(css.startsWith("HTTP/1.1 200 OK"));
        assertTrue(css.contains("Content-Type: text/css; charset=utf-8"));
        assertTrue(get(port, "/s/" + started.token + "/app.js").startsWith("HTTP/1.1 200 OK"));
        assertTrue(get(port, "/s/" + started.token + "/bluetooth.js").startsWith("HTTP/1.1 200 OK"));

        String code = service.getRuntimeSnapshot(1L).code;
        assertTrue(code.matches("\\d{6}"));
        String ok = postJson(port, "/api/checkin", joinJson(started.token, "2023001", code));
        assertTrue("actual: " + ok, ok.startsWith("HTTP/1.1 200 OK"));
        assertTrue(bodyOf(ok).contains("\"code\":\"OK\""));
        assertTrue(bodyOf(ok).contains("\"status\":\"present\""));
        assertEquals(Status.PRESENT, store.node(1L, "2023001").status);

        String duplicate = postJson(port, "/api/checkin", joinJson(started.token, "2023001", code));
        assertTrue(duplicate.startsWith("HTTP/1.1 200 OK"));
        assertTrue(bodyOf(duplicate).contains("\"code\":\"ALREADY_CHECKED_IN\""));

        String wrongCode = code.equals("000000") ? "000001" : "000000";
        String forbidden = postJson(port, "/api/checkin", joinJson(started.token, "2023002", wrongCode));
        assertTrue(forbidden.startsWith("HTTP/1.1 403 Forbidden"));
        assertTrue(bodyOf(forbidden).contains("\"code\":\"INVALID_CREDENTIALS\""));

        // 结束或关闭入口：停止服务并失效令牌
        manager.stop();
        assertFalse(manager.isRunning());
        assertFalse(service.isWebEnabled(1L));
        boolean refused = false;
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 500);
        } catch (IOException expected) {
            refused = true;
        }
        assertTrue("停止后应拒绝连接", refused);

        // 在同一场次重新开启：生成新令牌，旧令牌在被停止的端口不可再用
        String oldToken = started.token;
        WebStartResult restarted = manager.start(1L, 0);
        assertTrue(restarted.success);
        assertNotEquals(oldToken, restarted.token);
        assertTrue(get(restarted.port, "/s/" + restarted.token).startsWith("HTTP/1.1 200 OK"));
        String oldPage = get(restarted.port, "/s/" + oldToken);
        assertTrue(oldPage.startsWith("HTTP/1.1 410 Gone"));
        String oldPost = postJson(restarted.port, "/api/checkin", joinJson(oldToken, "2023003", code));
        assertTrue(oldPost.startsWith("HTTP/1.1 410 Gone"));

        // 结束场次后停止服务且无法再次开启
        manager.stop();
        service.endSession(1L);
        WebStartResult ended = manager.start(1L, 0);
        assertFalse(ended.success);
        assertFalse(manager.isRunning());
    }

    @Test
    public void thirtyConcurrentSubmissionsProduceExactlyOneSuccessPerStudent() throws Exception {
        WebStartResult started = manager.start(1L, 0);
        assertTrue(started.message, started.success);
        final int port = started.port;
        final String token = started.token;
        final String code = service.getRuntimeSnapshot(1L).code;

        // 30 个并发请求：3 名学生分别 12 / 10 / 8 次（每人不超过单学号 12 次/分钟限流）
        final List<String> students = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            students.add("2023001");
        }
        for (int i = 0; i < 10; i++) {
            students.add("2023002");
        }
        for (int i = 0; i < 8; i++) {
            students.add("2023003");
        }
        assertEquals(30, students.size());

        ExecutorService pool = Executors.newFixedThreadPool(30);
        CountDownLatch gate = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(30);
        ConcurrentLinkedQueue<String> failures = new ConcurrentLinkedQueue<>();
        try {
            for (final String stuNo : students) {
                pool.submit(() -> {
                    try {
                        gate.await(5, TimeUnit.SECONDS);
                        String resp = postJson(port, "/api/checkin", joinJson(token, stuNo, code));
                        if (!resp.startsWith("HTTP/1.1 200 OK")) {
                            failures.add(stuNo + " -> " + resp);
                            return;
                        }
                        String body = bodyOf(resp);
                        boolean ok = body.contains("\"code\":\"OK\"");
                        boolean already = body.contains("\"code\":\"ALREADY_CHECKED_IN\"");
                        if (!ok && !already) {
                            failures.add(stuNo + " unexpected body " + body);
                        }
                    } catch (Exception e) {
                        failures.add(stuNo + " exception " + e);
                    } finally {
                        done.countDown();
                    }
                });
            }
            gate.countDown();
            assertTrue("30 个并发签到应在 15 秒内完成", done.await(15, TimeUnit.SECONDS));
            assertTrue("并发失败: " + failures, failures.isEmpty());

            for (String stuNo : new String[]{"2023001", "2023002", "2023003"}) {
                assertEquals(Status.PRESENT, store.node(1L, stuNo).status);
                assertEquals(com.qtzero.attendance.domain.Source.WEB, store.node(1L, stuNo).source);
            }

            // 再次统计：每人恰好一次成功签到，其余为重复提交
            int actual = service.getSessionStat(1L).actual;
            assertEquals(3, actual);
            // 重复提交同一学生返回 ALREADY，且不会产生新状态
            String after = postJson(port, "/api/checkin", joinJson(token, "2023002", code));
            // 该学生已用 10 次 + 1 次 = 11 次，仍低于 12 次限流
            assertTrue("actual: " + after, after.startsWith("HTTP/1.1 200 OK"));
            assertTrue(bodyOf(after).contains("\"code\":\"ALREADY_CHECKED_IN\""));
        } finally {
            pool.shutdownNow();
            manager.stop();
        }
    }

    @Test
    public void startFailsWhenPortOccupiedAndCleansUpWebToken() throws Exception {
        ServerSocket occupied = new ServerSocket(0);
        try {
            int busyPort = occupied.getLocalPort();
            WebStartResult result = manager.start(1L, busyPort);
            assertFalse(result.success);
            assertFalse(manager.isRunning());
            assertFalse(service.isWebEnabled(1L));
            assertTrue(result.message.contains("端口"));
        } finally {
            occupied.close();
        }
    }

    @Test
    public void startFailsForManualModeSession() throws Exception {
        long manualId = service.createSession(FakeAttendanceStore.COURSE_ID, 10,
                com.qtzero.attendance.domain.SessionMode.MANUAL, false);
        WebStartResult result = manager.start(manualId, 0);
        assertFalse(result.success);
        assertFalse(manager.isRunning());
        assertTrue(result.message.contains("未启用局域网 Web 入口"));
    }
}