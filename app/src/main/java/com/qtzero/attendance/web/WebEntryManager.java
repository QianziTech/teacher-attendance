package com.qtzero.attendance.web;

import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.TimeProvider;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 负责路线 B 局域网 Web 入口的生命周期：启动服务、生成 URL、停止服务并失效令牌。
 */
public final class WebEntryManager {
    private final AttendanceService service;
    private final AssetProvider assets;
    private final TimeProvider time;
    private final LocalWebServer server = new LocalWebServer();

    private long sessionId = -1L;
    private String token;
    private List<String> urls = Collections.emptyList();
    private String primaryUrl;
    private String localUrl;
    private int port = -1;

    public WebEntryManager(AttendanceService service, AssetProvider assets, TimeProvider time) {
        this.service = service;
        this.assets = assets;
        this.time = time;
    }

    public synchronized WebStartResult start(long sessionId, int port) {
        if (server.isRunning() && this.sessionId == sessionId) {
            return currentResult("局域网 Web 签到已在运行");
        }
        if (server.isRunning()) {
            stopLocked();
        }
        if (port < 0 || port > 65535) {
            return WebStartResult.failure("HTTP 端口不合法");
        }
        String newToken;
        try {
            newToken = service.enableWeb(sessionId);
        } catch (RuntimeException e) {
            return WebStartResult.failure(e.getMessage() == null ? "无法开启局域网 Web 入口" : e.getMessage());
        }
        WebCheckInHandler handler = new WebCheckInHandler(service, assets, time);
        int boundPort;
        try {
            boundPort = server.start(port, handler);
        } catch (IOException e) {
            service.disableWeb();
            return WebStartResult.failure("端口 " + port + " 启动失败，可能已被占用或被系统限制，请修改 HTTP 端口后重试");
        } catch (RuntimeException e) {
            service.disableWeb();
            return WebStartResult.failure("Web 服务启动失败：" + (e.getMessage() == null ? "未知错误" : e.getMessage()));
        }
        this.sessionId = sessionId;
        this.token = newToken;
        this.port = boundPort;
        this.localUrl = "http://127.0.0.1:" + boundPort + "/s/" + newToken;
        List<String> addresses = NetworkAddressProvider.getLanIpv4Addresses();
        List<String> built = new ArrayList<>();
        for (String address : addresses) {
            built.add("http://" + address + ":" + boundPort + "/s/" + newToken);
        }
        this.urls = Collections.unmodifiableList(built);
        this.primaryUrl = built.isEmpty() ? null : built.get(0);
        String msg = built.isEmpty()
                ? "服务已启动，但未检测到局域网 IPv4 地址；请连接 Wi-Fi 或热点后重新开启"
                : "局域网 Web 签到已开启";
        return currentResult(msg);
    }

    public synchronized void stop() {
        stopLocked();
    }

    private void stopLocked() {
        server.stop();
        if (sessionId > 0L) {
            service.disableWeb();
        }
        sessionId = -1L;
        token = null;
        urls = Collections.emptyList();
        primaryUrl = null;
        localUrl = null;
        port = -1;
    }

    public synchronized boolean isRunning() {
        return server.isRunning();
    }

    public synchronized long getSessionId() {
        return sessionId;
    }

    public synchronized List<String> getUrls() {
        return urls;
    }

    public synchronized String getPrimaryUrl() {
        return primaryUrl;
    }

    public synchronized String getLocalUrl() {
        return localUrl;
    }

    public synchronized int getPort() {
        return port;
    }

    public synchronized String getToken() {
        return token;
    }

    private WebStartResult currentResult(String message) {
        return new WebStartResult(true, message, urls, primaryUrl, localUrl, port, token);
    }
}