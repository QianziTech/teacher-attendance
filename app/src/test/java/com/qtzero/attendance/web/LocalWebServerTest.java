package com.qtzero.attendance.web;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LocalWebServerTest {
    private static String send(int port, String raw) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 3000);
            socket.setSoTimeout(5000);
            OutputStream out = socket.getOutputStream();
            out.write(raw.getBytes(StandardCharsets.UTF_8));
            out.flush();
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[2048];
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

    @Test
    public void startHandleRequestsAndStop() throws Exception {
        LocalWebServer server = new LocalWebServer();
        int port = server.start(0, req -> HttpResponse.text(200, "ok " + req.path));
        assertTrue(server.isRunning());
        assertTrue(port > 0);
        assertEquals(port, server.getPort());

        String resp = send(port, "GET /health HTTP/1.1\r\nHost: localhost\r\n\r\n");
        assertTrue(resp.startsWith("HTTP/1.1 200 OK\r\n"));
        assertTrue(resp.contains("Content-Type: text/plain; charset=utf-8\r\n"));
        assertTrue(resp.contains("Cache-Control: no-store\r\n"));
        assertTrue(resp.contains("X-Content-Type-Options: nosniff\r\n"));
        assertTrue(resp.contains("Referrer-Policy: no-referrer\r\n"));
        assertTrue(resp.contains("Connection: close\r\n"));
        assertEquals("ok /health", bodyOf(resp));

        // 已启动时重复 start 应抛异常
        boolean threw = false;
        try {
            server.start(0, req -> HttpResponse.text(200, "x"));
        } catch (IllegalStateException expected) {
            threw = true;
        }
        assertTrue(threw);

        server.stop();
        assertFalse(server.isRunning());
        assertEquals(-1, server.getPort());
        boolean refused = false;
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 500);
        } catch (IOException expected) {
            refused = true;
        }
        assertTrue("停止后端口应无法连接", refused);

        // 停止后可重新启动
        int port2 = server.start(0, req -> HttpResponse.text(200, "again"));
        assertTrue(port2 > 0);
        assertEquals("again", bodyOf(send(port2, "GET / HTTP/1.1\r\nHost: x\r\n\r\n")));
        server.stop();
    }

    @Test
    public void rejectsOversizedBodyChunkedHeadersAndTraversal() throws Exception {
        LocalWebServer server = new LocalWebServer();
        int port = server.start(0, req -> HttpResponse.text(200, "ok"));
        try {
            String bigBody = send(port, "POST /api/checkin HTTP/1.1\r\nContent-Length: 5000\r\n\r\n");
            assertTrue(bigBody.startsWith("HTTP/1.1 400 Bad Request"));
            assertTrue(bigBody.contains("\"code\":\"BAD_REQUEST\""));

            String chunked = send(port, "POST /api/checkin HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n");
            assertTrue(chunked.startsWith("HTTP/1.1 400 Bad Request"));

            String hugeHeader = send(port, "GET / HTTP/1.1\r\nX-Big: " + repeat('a', 9000) + "\r\n\r\n");
            assertTrue(hugeHeader.startsWith("HTTP/1.1 400 Bad Request"));

            String traversal = send(port, "GET /../secret HTTP/1.1\r\n\r\n");
            assertTrue(traversal.startsWith("HTTP/1.1 400 Bad Request"));

            String backslash = send(port, "GET /a\\b HTTP/1.1\r\n\r\n");
            assertTrue(backslash.startsWith("HTTP/1.1 400 Bad Request"));

            String badVersion = send(port, "GET / HTTP/2.0\r\n\r\n");
            assertTrue(badVersion.startsWith("HTTP/1.1 400 Bad Request"));

            String badLine = send(port, "BADLINE\r\n\r\n");
            assertTrue(badLine.startsWith("HTTP/1.1 400 Bad Request"));

            String conflicting = send(port, "POST /api/checkin HTTP/1.1\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\na");
            assertTrue(conflicting.startsWith("HTTP/1.1 400 Bad Request"));
        } finally {
            server.stop();
        }
    }

    @Test
    public void handlerExceptionBecomes503() throws Exception {
        LocalWebServer server = new LocalWebServer();
        int port = server.start(0, req -> {
            throw new RuntimeException("boom");
        });
        try {
            String resp = send(port, "GET /health HTTP/1.1\r\nHost: x\r\n\r\n");
            assertTrue(resp.startsWith("HTTP/1.1 503 Service Unavailable"));
            assertTrue(resp.contains("\"code\":\"SERVICE_UNAVAILABLE\""));
        } finally {
            server.stop();
        }
    }

    @Test
    public void thirtyConcurrentRequestsAllSucceed() throws Exception {
        LocalWebServer server = new LocalWebServer();
        AtomicInteger counter = new AtomicInteger();
        int port = server.start(0, req -> {
            int n = counter.incrementAndGet();
            return HttpResponse.text(200, "ok-" + n + "-" + req.path);
        });
        ExecutorService pool = Executors.newFixedThreadPool(30);
        try {
            final int total = 30;
            CountDownLatch gate = new CountDownLatch(1);
            CountDownLatch done = new CountDownLatch(total);
            List<String> failures = new ArrayList<>();
            ConcurrentLinkedQueue<String> queue = new ConcurrentLinkedQueue<>();
            for (int i = 0; i < total; i++) {
                pool.submit(() -> {
                    try {
                        gate.await(5, TimeUnit.SECONDS);
                        String r = send(port, "GET /ping?i=" + System.nanoTime() + " HTTP/1.1\r\nHost: x\r\n\r\n");
                        if (!r.startsWith("HTTP/1.1 200 OK") || !bodyOf(r).startsWith("ok-")) {
                            queue.add("bad response: " + r);
                        }
                    } catch (Exception e) {
                        queue.add("exception: " + e);
                    } finally {
                        done.countDown();
                    }
                });
            }
            gate.countDown();
            assertTrue("30 个并发请求应在 15 秒内完成", done.await(15, TimeUnit.SECONDS));
            failures.addAll(queue);
            assertTrue("并发失败: " + failures, failures.isEmpty());
            assertEquals(total, counter.get());
        } finally {
            pool.shutdownNow();
            server.stop();
        }
    }

    @Test
    public void invalidStartArgumentsAreRejected() throws Exception {
        LocalWebServer server = new LocalWebServer();
        boolean threw = false;
        try {
            server.start(0, null);
        } catch (IllegalArgumentException expected) {
            threw = true;
        }
        assertTrue(threw);
        assertFalse(server.isRunning());
    }

    private static String repeat(char c, int count) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            sb.append(c);
        }
        return sb.toString();
    }
}