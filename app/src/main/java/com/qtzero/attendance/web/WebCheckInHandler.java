package com.qtzero.attendance.web;

import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.CheckInRequest;
import com.qtzero.attendance.domain.CheckInResult;
import com.qtzero.attendance.domain.ResultCode;
import com.qtzero.attendance.domain.Source;
import com.qtzero.attendance.domain.TimeProvider;
import com.qtzero.attendance.domain.WebPageInfo;
import com.qtzero.attendance.util.TimeFmt;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class WebCheckInHandler implements LocalWebServer.RequestHandler {
    private static final String CONTENT_SECURITY_POLICY =
            "default-src 'self'; script-src 'self'; style-src 'self'; connect-src 'self'; "
                    + "frame-ancestors 'none'; base-uri 'none'; form-action 'self'";
    private static final Set<String> ALLOWED_FIELDS =
            new HashSet<>(Arrays.asList("token", "stuNo", "code"));
    private static final Set<String> STATIC_FILES = new HashSet<>(
            Arrays.asList("style.css", "app.js", "bluetooth.js"));

    private final AttendanceService service;
    private final AssetProvider assets;
    private final RateLimiter ipLimiter;
    private final RateLimiter studentLimiter;

    public WebCheckInHandler(AttendanceService service, AssetProvider assets, TimeProvider time) {
        this.service = service;
        this.assets = assets;
        this.ipLimiter = new RateLimiter(120, 60_000L, time);
        this.studentLimiter = new RateLimiter(12, 60_000L, time);
    }

    @Override
    public HttpResponse handle(HttpRequest request) {
        String method = request.method;
        String path = request.path;

        if ("GET".equals(method) && "/health".equals(path)) {
            return HttpResponse.json(200, "{\"ok\":true}");
        }
        if ("POST".equals(method) && "/api/checkin".equals(path)) {
            return handleCheckIn(request);
        }
        if ("GET".equals(method)) {
            if ("/style.css".equals(path) || "/app.js".equals(path) || "/bluetooth.js".equals(path)) {
                return serveStatic(path.substring(1));
            }
            if (path.startsWith("/s/")) {
                return handlePageGet(path);
            }
        }
        if ("POST".equals(method) || "GET".equals(method)) {
            return HttpResponse.json(404,
                    "{\"ok\":false,\"code\":\"NOT_FOUND\",\"message\":" + MiniJson.quote("页面不存在") + "}");
        }
        return HttpResponse.json(405,
                "{\"ok\":false,\"code\":\"METHOD_NOT_ALLOWED\",\"message\":" + MiniJson.quote("请求方法不支持") + "}");
    }

    private HttpResponse handlePageGet(String path) {
        String rest = path.substring(3);
        String token;
        String file = "";
        int slash = rest.indexOf('/');
        if (slash >= 0) {
            token = rest.substring(0, slash);
            file = rest.substring(slash + 1);
        } else {
            token = rest;
        }
        WebPageInfo info = service.getWebPageInfo(token);
        if (info == null) {
            return closedPage();
        }
        if (!file.isEmpty()) {
            if (!STATIC_FILES.contains(file)) {
                return HttpResponse.json(404,
                        "{\"ok\":false,\"code\":\"NOT_FOUND\",\"message\":" + MiniJson.quote("资源不存在") + "}");
            }
            return serveStatic(file);
        }
        try {
            byte[] template = assets.loadAsset("index.html");
            String html = new String(template, StandardCharsets.UTF_8);
            long minutes = Math.max(0L, (info.lateAfter - info.startTime) / 60_000L);
            html = html.replace("{{COURSE_NAME}}", escapeHtml(info.courseName))
                    .replace("{{CLASS_NAME}}",
                            escapeHtml(info.className == null || info.className.trim().isEmpty()
                                    ? "未填写班级" : info.className))
                    .replace("{{SESSION_TIME}}", escapeHtml(TimeFmt.formatSessionTime(info.startTime)))
                    .replace("{{LATE_HINT}}", escapeHtml("开课后 " + minutes + " 分钟内签到记为已到，超时记为迟到"))
                    .replace("{{DEMO_HINT}}", info.demo ? "演示场次" : "");
            return HttpResponse.html(200, html)
                    .withHeader("Content-Security-Policy", CONTENT_SECURITY_POLICY);
        } catch (IOException e) {
            return HttpResponse.html(503,
                    "<!doctype html><html><head><meta charset=\"utf-8\"><title>签到服务不可用</title></head>"
                            + "<body><h1>签到服务暂时不可用</h1><p>请稍后重试或联系教师。</p></body></html>");
        }
    }

    private HttpResponse serveStatic(String file) {
        String contentType;
        if ("style.css".equals(file)) {
            contentType = "text/css; charset=utf-8";
        } else if ("app.js".equals(file) || "bluetooth.js".equals(file)) {
            contentType = "application/javascript; charset=utf-8";
        } else {
            return HttpResponse.json(404,
                    "{\"ok\":false,\"code\":\"NOT_FOUND\",\"message\":" + MiniJson.quote("资源不存在") + "}");
        }
        try {
            byte[] bytes = assets.loadAsset(file);
            return HttpResponse.bytes(200, contentType, bytes);
        } catch (IOException e) {
            return HttpResponse.json(404,
                    "{\"ok\":false,\"code\":\"NOT_FOUND\",\"message\":" + MiniJson.quote("资源不存在") + "}");
        }
    }

    private HttpResponse handleCheckIn(HttpRequest request) {
        if (!ipLimiter.allow("ip:" + request.remoteIp)) {
            return rateLimited();
        }
        Map<String, String> fields;
        String contentType = request.header("content-type");
        if (contentType == null) {
            return badRequest();
        }
        String mime = contentType.split(";", 2)[0].trim().toLowerCase(Locale.US);
        try {
            if ("application/json".equals(mime)) {
                fields = MiniJson.parseFlatObject(request.bodyText());
            } else if ("application/x-www-form-urlencoded".equals(mime)) {
                fields = parseForm(request.bodyText());
            } else {
                return badRequest();
            }
        } catch (MiniJson.JsonException | UnsupportedEncodingException | IllegalArgumentException e) {
            return badRequest();
        }
        if (!fields.keySet().equals(ALLOWED_FIELDS)) {
            return badRequest();
        }
        String token = fields.get("token") == null ? "" : fields.get("token").trim().toLowerCase(Locale.US);
        String stuNo = fields.get("stuNo") == null ? "" : fields.get("stuNo").trim();
        String code = fields.get("code") == null ? "" : fields.get("code").trim();
        if (!AttendanceService.isValidHexToken(token) || stuNo.isEmpty() || stuNo.length() > 32
                || code.length() != 6 || !AttendanceService.isDigits(code)) {
            return badRequest();
        }
        if (!studentLimiter.allow("stu:" + request.remoteIp + ":" + stuNo)) {
            return rateLimited();
        }

        CheckInResult result = service.checkIn(new CheckInRequest(token, stuNo, code, null), Source.WEB);
        int httpStatus;
        String codeOut;
        String message = result.message;
        switch (result.code) {
            case OK_PRESENT:
            case OK_LATE:
                httpStatus = 200;
                codeOut = "OK";
                break;
            case ALREADY_CHECKED_IN:
                httpStatus = 200;
                codeOut = "ALREADY_CHECKED_IN";
                break;
            case INVALID_CODE:
            case NOT_IN_ROSTER:
                httpStatus = 403;
                codeOut = "INVALID_CREDENTIALS";
                message = CheckInResult.messageFor(ResultCode.INVALID_CODE);
                break;
            case NEEDS_TEACHER:
                httpStatus = 409;
                codeOut = "NEEDS_TEACHER";
                break;
            case INVALID_TOKEN:
            case ENTRY_CLOSED:
            case SESSION_CLOSED:
                httpStatus = 410;
                codeOut = "ENTRY_CLOSED";
                message = CheckInResult.messageFor(ResultCode.INVALID_TOKEN);
                break;
            case RATE_LIMITED:
                httpStatus = 429;
                codeOut = "RATE_LIMITED";
                break;
            case BAD_REQUEST:
                httpStatus = 400;
                codeOut = "BAD_REQUEST";
                break;
            case DB_ERROR:
            default:
                httpStatus = 503;
                codeOut = "SERVICE_UNAVAILABLE";
                message = CheckInResult.messageFor(ResultCode.DB_ERROR);
        }
        boolean ok = httpStatus == 200;
        String statusValue = result.status == null ? "" : result.status.code;
        String json = "{\"ok\":" + (ok ? "true" : "false")
                + ",\"code\":" + MiniJson.quote(codeOut)
                + ",\"status\":" + MiniJson.quote(statusValue)
                + ",\"message\":" + MiniJson.quote(message) + "}";
        return HttpResponse.json(httpStatus, json);
    }

    private static Map<String, String> parseForm(String body) throws UnsupportedEncodingException {
        Map<String, String> out = new LinkedHashMap<>();
        if (body == null || body.isEmpty()) {
            return out;
        }
        String[] pairs = body.split("&", -1);
        for (String pair : pairs) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                throw new IllegalArgumentException("bad form pair");
            }
            String key = URLDecoder.decode(pair.substring(0, eq), "UTF-8");
            String value = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
            if (out.containsKey(key)) {
                throw new IllegalArgumentException("duplicate form key");
            }
            out.put(key, value);
        }
        return out;
    }

    private static HttpResponse badRequest() {
        return HttpResponse.json(400,
                "{\"ok\":false,\"code\":\"BAD_REQUEST\",\"message\":" + MiniJson.quote("请求格式不正确") + "}");
    }

    private static HttpResponse rateLimited() {
        return HttpResponse.json(429,
                "{\"ok\":false,\"code\":\"RATE_LIMITED\",\"message\":"
                        + MiniJson.quote("提交过于频繁，请稍后重试") + "}");
    }

    private static HttpResponse closedPage() {
        return HttpResponse.html(410,
                "<!doctype html><html><head><meta charset=\"utf-8\"><title>签到入口已关闭</title></head>"
                        + "<body><h1>签到入口已关闭或已过期</h1>"
                        + "<p>请联系教师确认新的访问网址与签到码。</p></body></html>")
                .withHeader("Content-Security-Policy", CONTENT_SECURITY_POLICY);
    }

    private static String escapeHtml(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&':
                    sb.append("&amp;");
                    break;
                case '<':
                    sb.append("&lt;");
                    break;
                case '>':
                    sb.append("&gt;");
                    break;
                case '"':
                    sb.append("&quot;");
                    break;
                case '\'':
                    sb.append("&#39;");
                    break;
                default:
                    sb.append(c);
            }
        }
        return sb.toString();
    }
}