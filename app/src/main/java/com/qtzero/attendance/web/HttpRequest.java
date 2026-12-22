package com.qtzero.attendance.web;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;

public final class HttpRequest {
    public final String method;
    public final String path;
    public final String query;
    public final Map<String, String> headers;
    public final byte[] body;
    public final String remoteIp;

    public HttpRequest(String method, String path, String query, Map<String, String> headers,
                       byte[] body, String remoteIp) {
        this.method = method;
        this.path = path;
        this.query = query;
        this.headers = Collections.unmodifiableMap(headers);
        this.body = body == null ? new byte[0] : body;
        this.remoteIp = remoteIp == null ? "" : remoteIp;
    }

    public String header(String name) {
        return headers.get(name == null ? null : name.toLowerCase());
    }

    public String bodyText() {
        return new String(body, StandardCharsets.UTF_8);
    }
}