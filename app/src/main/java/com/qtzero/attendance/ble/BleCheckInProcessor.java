package com.qtzero.attendance.ble;

import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.CheckInRequest;
import com.qtzero.attendance.domain.CheckInResult;
import com.qtzero.attendance.domain.ResultCode;
import com.qtzero.attendance.domain.Source;
import com.qtzero.attendance.domain.Status;
import com.qtzero.attendance.domain.TimeProvider;
import com.qtzero.attendance.web.MiniJson;
import com.qtzero.attendance.web.RateLimiter;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 路线 A 业务处理：把重组后的 CHECKIN JSON 交给统一业务层 {@link AttendanceService#checkIn}。
 *
 * <p>字段与路线 B 一致，另加 requestId；令牌按 BLE 入口独立校验，签到码与 Web 共用。
 * 限流：每连接 60 秒 30 次、每学号 60 秒 12 次（BLE 无 IP 维度）。
 */
public final class BleCheckInProcessor {
    private static final Set<String> ALLOWED_FIELDS =
            new HashSet<>(Arrays.asList("token", "stuNo", "code", "requestId"));
    public static final int MAX_CONNECTION_REQUESTS_PER_MIN = 30;
    public static final int MAX_STUDENT_REQUESTS_PER_MIN = 12;

    private final AttendanceService service;
    private final RateLimiter connectionLimiter;
    private final RateLimiter studentLimiter;

    public static final class Outcome {
        public final int resultCode;
        public final int status;
        public final String message;

        Outcome(int resultCode, int status, String message) {
            this.resultCode = resultCode;
            this.status = status;
            this.message = message;
        }
    }

    public BleCheckInProcessor(AttendanceService service, TimeProvider time) {
        this.service = service;
        this.connectionLimiter = new RateLimiter(MAX_CONNECTION_REQUESTS_PER_MIN, 60_000L, time);
        this.studentLimiter = new RateLimiter(MAX_STUDENT_REQUESTS_PER_MIN, 60_000L, time);
    }

    public Outcome process(byte[] payload, String connectionId) {
        if (payload == null || payload.length == 0 || payload.length > GattProtocol.MAX_TOTAL_PAYLOAD) {
            return outcome(GattProtocol.RESULT_BAD_REQUEST, GattProtocol.STATUS_NONE);
        }
        Map<String, String> fields;
        try {
            fields = MiniJson.parseFlatObject(new String(payload, StandardCharsets.UTF_8));
        } catch (MiniJson.JsonException e) {
            return outcome(GattProtocol.RESULT_BAD_REQUEST, GattProtocol.STATUS_NONE);
        }
        if (!fields.keySet().equals(ALLOWED_FIELDS)) {
            return outcome(GattProtocol.RESULT_BAD_REQUEST, GattProtocol.STATUS_NONE);
        }
        String token = fields.get("token").trim().toLowerCase(java.util.Locale.US);
        String stuNo = fields.get("stuNo").trim();
        String code = fields.get("code").trim();
        String requestId = fields.get("requestId").trim();
        if (!AttendanceService.isValidHexToken(token) || stuNo.isEmpty() || stuNo.length() > 32
                || code.length() != 6 || !AttendanceService.isDigits(code)
                || requestId.isEmpty() || requestId.length() > 36) {
            return outcome(GattProtocol.RESULT_BAD_REQUEST, GattProtocol.STATUS_NONE);
        }
        if (!connectionLimiter.allow("conn:" + connectionId)) {
            return outcome(GattProtocol.RESULT_RATE_LIMITED, GattProtocol.STATUS_NONE);
        }
        if (!studentLimiter.allow("stu:" + stuNo)) {
            return outcome(GattProtocol.RESULT_RATE_LIMITED, GattProtocol.STATUS_NONE);
        }
        CheckInResult result = service.checkIn(new CheckInRequest(token, stuNo, code, requestId), Source.BLE);
        return outcome(resultByte(result.code), statusByte(result.status), result.message);
    }

    public void clearLimits() {
        connectionLimiter.clear();
        studentLimiter.clear();
    }

    static int resultByte(ResultCode code) {
        if (code == null) {
            return GattProtocol.RESULT_DB_ERROR;
        }
        switch (code) {
            case OK_PRESENT:
                return GattProtocol.RESULT_OK_PRESENT;
            case OK_LATE:
                return GattProtocol.RESULT_OK_LATE;
            case ALREADY_CHECKED_IN:
                return GattProtocol.RESULT_ALREADY;
            case NEEDS_TEACHER:
                return GattProtocol.RESULT_NEEDS_TEACHER;
            case INVALID_CODE:
            case NOT_IN_ROSTER:
                return GattProtocol.RESULT_INVALID_CREDENTIALS;
            case INVALID_TOKEN:
            case ENTRY_CLOSED:
            case SESSION_CLOSED:
                return GattProtocol.RESULT_ENTRY_CLOSED;
            case RATE_LIMITED:
                return GattProtocol.RESULT_RATE_LIMITED;
            case BAD_REQUEST:
                return GattProtocol.RESULT_BAD_REQUEST;
            case DB_ERROR:
            default:
                return GattProtocol.RESULT_DB_ERROR;
        }
    }

    static int statusByte(Status status) {
        if (status == Status.PRESENT) {
            return GattProtocol.STATUS_PRESENT;
        }
        if (status == Status.LATE) {
            return GattProtocol.STATUS_LATE;
        }
        return GattProtocol.STATUS_NONE;
    }

    private static Outcome outcome(int resultCode, int status) {
        return outcome(resultCode, status, null);
    }

    private static Outcome outcome(int resultCode, int status, String message) {
        return new Outcome(resultCode, status, message);
    }
}
