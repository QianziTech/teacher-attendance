package com.qtzero.attendance.web;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class WebStartResult {
    public final boolean success;
    public final String message;
    public final List<String> urls;
    public final String primaryUrl;
    public final String localUrl;
    public final int port;
    public final String token;

    public WebStartResult(boolean success, String message, List<String> urls,
                          String primaryUrl, String localUrl, int port, String token) {
        this.success = success;
        this.message = message;
        this.urls = urls == null ? new ArrayList<>() : Collections.unmodifiableList(new ArrayList<>(urls));
        this.primaryUrl = primaryUrl;
        this.localUrl = localUrl;
        this.port = port;
        this.token = token;
    }

    public static WebStartResult failure(String message) {
        return new WebStartResult(false, message, null, null, null, -1, null);
    }
}