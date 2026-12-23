package com.qtzero.attendance.domain;

import com.qtzero.attendance.data.model.AttendanceRecord;
import com.qtzero.attendance.data.model.AttendanceSession;

import java.util.List;

public final class AttendanceService {
    private final AttendanceStore store;
    private final TokenManager tokens;
    private final TimeProvider time;

    public AttendanceService(AttendanceStore store, TokenManager tokens, TimeProvider time) {
        this.store = store;
        this.tokens = tokens;
        this.time = time;
    }

    public long now() {
        return time.now();
    }

    public AttendanceSession getOngoingSession() {
        return store.getOngoingSession();
    }

    public AttendanceSession getSession(long sessionId) {
        return store.getSession(sessionId);
    }

    public void ensureAttached() {
        AttendanceSession ongoing = store.getOngoingSession();
        if (ongoing != null) {
            tokens.attachSession(ongoing.id, now());
        }
    }

    public long createSession(long courseId, int lateMinutes, SessionMode mode, boolean demo) {
        long start = now();
        long lateAfter = SessionPolicy.lateAfter(start, lateMinutes);
        long id = store.createSessionWithSnapshot(courseId, start, lateAfter,
                mode == null ? SessionMode.MANUAL : mode, demo);
        tokens.attachSession(id, start);
        return id;
    }

    public String enableWeb(long sessionId) {
        AttendanceSession session = store.getSession(sessionId);
        if (session == null) {
            throw new IllegalStateException("场次不存在");
        }
        if (!session.ongoing()) {
            throw new IllegalStateException("场次已结束");
        }
        if (!session.mode.allowsWeb()) {
            throw new IllegalStateException("该场次未启用局域网 Web 入口");
        }
        tokens.attachSession(sessionId, now());
        return tokens.enableWeb(sessionId, now());
    }

    public void disableWeb() {
        tokens.disableWeb();
    }

    public String enableBle(long sessionId) {
        AttendanceSession session = store.getSession(sessionId);
        if (session == null) {
            throw new IllegalStateException("场次不存在");
        }
        if (!session.ongoing()) {
            throw new IllegalStateException("场次已结束");
        }
        if (!session.mode.allowsBle()) {
            throw new IllegalStateException("该场次未启用蓝牙入口");
        }
        tokens.attachSession(sessionId, now());
        return tokens.enableBle(sessionId, now());
    }

    public void disableBle() {
        tokens.disableBle();
    }

    public String refreshCode(long sessionId) {
        AttendanceSession session = store.getSession(sessionId);
        if (session == null || !session.ongoing()) {
            throw new IllegalStateException("场次已结束，无法刷新签到码");
        }
        return tokens.refreshCode(sessionId, now());
    }

    public TokenManager.RuntimeSnapshot getRuntimeSnapshot(long sessionId) {
        return tokens.snapshot(sessionId, now());
    }

    public boolean isWebEnabled(long sessionId) {
        return tokens.snapshot(sessionId, now()).webEnabled;
    }

    public boolean isBleEnabled(long sessionId) {
        return tokens.snapshot(sessionId, now()).bleEnabled;
    }

    public WebPageInfo getWebPageInfo(String token) {
        long sessionId = tokens.sessionIdForWebToken(token);
        if (sessionId <= 0L) {
            return null;
        }
        AttendanceSession session = store.getSession(sessionId);
        if (session == null || !session.ongoing()) {
            return null;
        }
        return new WebPageInfo(session.id, session.courseName, session.className,
                session.startTime, session.lateAfter, session.mode, session.demo);
    }

    public CheckInResult checkIn(CheckInRequest request, Source source) {
        if (request == null || source == null || (source != Source.WEB && source != Source.BLE)) {
            return CheckInResult.error(ResultCode.BAD_REQUEST);
        }
        String token = request.token;
        String stuNo = request.stuNo == null ? "" : request.stuNo.trim();
        String code = request.code == null ? "" : request.code.trim();
        if (!isValidHexToken(token) || stuNo.isEmpty() || stuNo.length() > 32
                || code.length() != 6 || !isDigits(code)) {
            return CheckInResult.error(ResultCode.BAD_REQUEST);
        }
        if (source == Source.BLE && request.requestId != null && request.requestId.length() > 36) {
            return CheckInResult.error(ResultCode.BAD_REQUEST);
        }

        long now = now();
        long sessionId = source == Source.WEB
                ? tokens.sessionIdForWebToken(token)
                : tokens.sessionIdForBleToken(token);
        if (sessionId <= 0L) {
            return CheckInResult.error(ResultCode.INVALID_TOKEN);
        }
        if (!tokens.validateCode(code, now)) {
            return CheckInResult.error(ResultCode.INVALID_CODE);
        }

        AutoCheckInOutcome outcome;
        try {
            outcome = store.tryAutoCheckIn(sessionId, stuNo, source, now);
        } catch (RuntimeException e) {
            return CheckInResult.error(ResultCode.DB_ERROR);
        }
        if (outcome == null || outcome.code == null) {
            return CheckInResult.error(ResultCode.DB_ERROR);
        }
        return CheckInResult.of(outcome.code, outcome.status);
    }

    /**
     * 仅设置页演示使用：跳过入口令牌与签到码校验，直接验证统一条件更新、防重与人工优先。
     */
    public CheckInResult mockAutoCheckIn(long sessionId, String stuNo) {
        AttendanceSession session = store.getSession(sessionId);
        if (session == null || !session.ongoing()) {
            return CheckInResult.error(ResultCode.SESSION_CLOSED);
        }
        if (stuNo == null || stuNo.trim().isEmpty()) {
            return CheckInResult.error(ResultCode.BAD_REQUEST);
        }
        try {
            AutoCheckInOutcome outcome = store.tryAutoCheckIn(sessionId, stuNo.trim(), Source.BLE, now());
            if (outcome == null || outcome.code == null) {
                return CheckInResult.error(ResultCode.DB_ERROR);
            }
            return CheckInResult.of(outcome.code, outcome.status);
        } catch (RuntimeException e) {
            return CheckInResult.error(ResultCode.DB_ERROR);
        }
    }

    public void setManualStatus(long sessionId, long studentId, Status status) {
        store.setManualStatus(sessionId, studentId, status, now());
    }

    public void unlockRecord(long sessionId, long studentId) {
        store.unlockRecord(sessionId, studentId, now());
    }

    public void endSession(long sessionId) {
        try {
            store.endSession(sessionId, now());
        } finally {
            tokens.detachSession(sessionId);
        }
    }

    public SessionStat getSessionStat(long sessionId) {
        return store.getSessionStat(sessionId);
    }

    public List<AttendanceRecord> listRecords(long sessionId) {
        return store.listRecords(sessionId);
    }

    public List<StudentStat> getCourseStudentStats(long courseId) {
        return store.getCourseStudentStats(courseId);
    }

    public List<AttendanceSession> listSessions(Long courseId, boolean includeOngoing) {
        return store.listSessions(courseId, includeOngoing);
    }

    public static boolean isValidHexToken(String token) {
        if (token == null || token.length() != 32) {
            return false;
        }
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    public static boolean isDigits(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }
}