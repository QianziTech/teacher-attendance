package com.qtzero.attendance.web;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

public final class HttpResponse {
    public final int status;
    public final String contentType;
    public final byte[] body;
    public final Map<String, String> headers = new LinkedHashMap<>();

    public HttpResponse(int status, String contentType, byte[] body) {
        this.status = status;
        this.contentType = contentType;
        this.body = body == null ? new byte[0] : body;
    }

    public static HttpResponse json(int status, String json) {
        return new HttpResponse(status, "application/json; charset=utf-8",
                json.getBytes(StandardCharsets.UTF_8));
    }

    public static HttpResponse html(int status, String html) {
        return new HttpResponse(status, "text/html; charset=utf-8",
                html.getBytes(StandardCharsets.UTF_8));
    }

    public static HttpResponse text(int status, String text) {
        return new HttpResponse(status, "text/plain; charset=utf-8",
                text.getBytes(StandardCharsets.UTF_8));
    }

    public static HttpResponse bytes(int status, String contentType, byte[] body) {
        return new HttpResponse(status, contentType, body);
    }

    public HttpResponse withHeader(String name, String value) {
        if (name != null && value != null) {
            headers.put(name, value.replace("\r", "").replace("\n", ""));
        }
        return this;
    }
}