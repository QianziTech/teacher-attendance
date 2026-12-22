package com.qtzero.attendance.web;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 轻量 HTTP/1.1 服务：仅支持 GET/POST、Content-Length、固定大小限制，Connection: close。
 */
public final class LocalWebServer {
    public interface RequestHandler {
        HttpResponse handle(HttpRequest request);
    }

    public static final int MAX_HEADER_BYTES = 8192;
    public static final int MAX_BODY_BYTES = 4096;
    private static final int WORKER_THREADS = 32;
    private static final int SOCKET_TIMEOUT_MS = 5000;

    private volatile boolean running;
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private ExecutorService workers;
    private int port = -1;
    private RequestHandler handler;

    public synchronized int start(int port, RequestHandler handler) throws IOException {
        if (running) {
            throw new IllegalStateException("Web 服务已启动");
        }
        if (handler == null) {
            throw new IllegalArgumentException("handler 不能为空");
        }
        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress(port), 64);
        this.serverSocket = ss;
        this.port = ss.getLocalPort();
        this.handler = handler;
        final AtomicInteger seq = new AtomicInteger(0);
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, "web-worker-" + seq.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
        this.workers = Executors.newFixedThreadPool(WORKER_THREADS, factory);
        this.running = true;
        this.acceptThread = new Thread(() -> acceptLoop(ss), "web-accept");
        this.acceptThread.setDaemon(true);
        this.acceptThread.start();
        return this.port;
    }

    public synchronized void stop() {
        running = false;
        ServerSocket ss = serverSocket;
        serverSocket = null;
        if (ss != null) {
            try {
                ss.close();
            } catch (IOException ignored) {
            }
        }
        if (workers != null) {
            workers.shutdownNow();
            workers = null;
        }
        acceptThread = null;
        handler = null;
        port = -1;
    }

    public boolean isRunning() {
        return running;
    }

    public int getPort() {
        return port;
    }

    private void acceptLoop(ServerSocket ss) {
        while (running) {
            try {
                final Socket socket = ss.accept();
                try {
                    workers.execute(() -> serve(socket));
                } catch (RejectedExecutionException e) {
                    closeQuietly(socket);
                }
            } catch (IOException e) {
                if (!running) {
                    break;
                }
            }
        }
    }

    private void serve(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(SOCKET_TIMEOUT_MS);
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = new BufferedOutputStream(s.getOutputStream());
            HttpRequest request;
            try {
                request = readRequest(in, s);
            } catch (BadRequestException e) {
                writeResponse(out, HttpResponse.json(400,
                        "{\"ok\":false,\"code\":\"BAD_REQUEST\",\"message\":" + MiniJson.quote("请求格式不正确") + "}"));
                return;
            }
            HttpResponse response;
            try {
                response = handler == null ? HttpResponse.json(503,
                        "{\"ok\":false,\"code\":\"SERVICE_UNAVAILABLE\",\"message\":" + MiniJson.quote("签到服务暂时不可用，请稍后重试") + "}")
                        : handler.handle(request);
                if (response == null) {
                    response = HttpResponse.json(503,
                            "{\"ok\":false,\"code\":\"SERVICE_UNAVAILABLE\",\"message\":" + MiniJson.quote("签到服务暂时不可用，请稍后重试") + "}");
                }
            } catch (RuntimeException e) {
                response = HttpResponse.json(503,
                        "{\"ok\":false,\"code\":\"SERVICE_UNAVAILABLE\",\"message\":" + MiniJson.quote("签到服务暂时不可用，请稍后重试") + "}");
            }
            writeResponse(out, response);
        } catch (IOException ignored) {
        }
    }

    private HttpRequest readRequest(InputStream in, Socket socket) throws IOException, BadRequestException {
        int[] budget = new int[]{MAX_HEADER_BYTES};
        String requestLine = readLine(in, budget);
        if (requestLine == null || requestLine.trim().isEmpty()) {
            throw new BadRequestException();
        }
        String[] parts = requestLine.split(" ", 3);
        if (parts.length != 3) {
            throw new BadRequestException();
        }
        String method = parts[0].toUpperCase();
        String target = parts[1];
        String version = parts[2];
        if (!"GET".equals(method) && !"POST".equals(method)) {
            // 交由 handler 决定 405 或 404；这里只校验请求行格式
        }
        if (!version.startsWith("HTTP/1.")) {
            throw new BadRequestException();
        }
        if (!target.startsWith("/") || target.contains("..") || target.contains("\\")
                || target.indexOf('\0') >= 0) {
            throw new BadRequestException();
        }
        String path;
        String query = "";
        int q = target.indexOf('?');
        if (q >= 0) {
            path = target.substring(0, q);
            query = target.substring(q + 1);
        } else {
            path = target;
        }

        Map<String, String> headers = new LinkedHashMap<>();
        int headerCount = 0;
        while (true) {
            String line = readLine(in, budget);
            if (line == null) {
                throw new BadRequestException();
            }
            if (line.isEmpty()) {
                break;
            }
            if (++headerCount > 100) {
                throw new BadRequestException();
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw new BadRequestException();
            }
            String name = line.substring(0, colon).trim().toLowerCase();
            String value = line.substring(colon + 1).trim();
            String previous = headers.get(name);
            if (previous != null && "content-length".equals(name) && !previous.equals(value)) {
                throw new BadRequestException();
            }
            headers.put(name, value);
        }

        String transferEncoding = headers.get("transfer-encoding");
        if (transferEncoding != null && !transferEncoding.isEmpty()) {
            throw new BadRequestException();
        }

        int contentLength = 0;
        String lengthHeader = headers.get("content-length");
        if (lengthHeader != null) {
            try {
                contentLength = Integer.parseInt(lengthHeader);
            } catch (NumberFormatException e) {
                throw new BadRequestException();
            }
            if (contentLength < 0 || contentLength > MAX_BODY_BYTES) {
                throw new BadRequestException();
            }
        }

        byte[] body = new byte[contentLength];
        int offset = 0;
        while (offset < contentLength) {
            int read = in.read(body, offset, contentLength - offset);
            if (read < 0) {
                throw new BadRequestException();
            }
            offset += read;
        }

        String remoteIp = "";
        if (socket.getInetAddress() != null) {
            remoteIp = socket.getInetAddress().getHostAddress();
        }
        return new HttpRequest(method, path, query, headers, body, remoteIp);
    }

    private static String readLine(InputStream in, int[] budget) throws IOException, BadRequestException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        boolean any = false;
        while (true) {
            int b = in.read();
            if (b < 0) {
                if (!any) {
                    return null;
                }
                throw new BadRequestException();
            }
            any = true;
            if (b == '\n') {
                break;
            }
            if (b == '\r') {
                continue;
            }
            if (--budget[0] < 0 || buf.size() > MAX_HEADER_BYTES) {
                throw new BadRequestException();
            }
            buf.write(b);
        }
        budget[0] -= 2;
        if (budget[0] < 0) {
            throw new BadRequestException();
        }
        return new String(buf.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static void writeResponse(OutputStream out, HttpResponse response) throws IOException {
        StringBuilder head = new StringBuilder();
        head.append("HTTP/1.1 ").append(response.status).append(' ')
                .append(statusText(response.status)).append("\r\n");
        if (response.contentType != null) {
            head.append("Content-Type: ").append(response.contentType).append("\r\n");
        }
        head.append("Content-Length: ").append(response.body.length).append("\r\n");
        head.append("Cache-Control: no-store\r\n");
        head.append("X-Content-Type-Options: nosniff\r\n");
        head.append("Referrer-Policy: no-referrer\r\n");
        for (Map.Entry<String, String> entry : response.headers.entrySet()) {
            if ("Content-Length".equalsIgnoreCase(entry.getKey())
                    || "Content-Type".equalsIgnoreCase(entry.getKey())
                    || "Connection".equalsIgnoreCase(entry.getKey())) {
                continue;
            }
            head.append(entry.getKey()).append(": ")
                    .append(entry.getValue().replace("\r", "").replace("\n", "")).append("\r\n");
        }
        head.append("Connection: close\r\n\r\n");
        out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        out.write(response.body);
        out.flush();
    }

    private static String statusText(int status) {
        switch (status) {
            case 200:
                return "OK";
            case 400:
                return "Bad Request";
            case 403:
                return "Forbidden";
            case 404:
                return "Not Found";
            case 405:
                return "Method Not Allowed";
            case 409:
                return "Conflict";
            case 410:
                return "Gone";
            case 429:
                return "Too Many Requests";
            case 500:
                return "Internal Server Error";
            case 503:
            default:
                return "Service Unavailable";
        }
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private static final class BadRequestException extends Exception {
    }
}