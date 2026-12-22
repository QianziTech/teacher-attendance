package com.qtzero.attendance.domain;

import com.qtzero.attendance.data.model.AttendanceRecord;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AttendanceServiceTest {
    private static final long SESSION_ID = 1L;
    private static final long T0 = FakeAttendanceStore.START;

    private FakeAttendanceStore store;
    private TokenManager tokens;
    private AttendanceService service;
    private long now;

    @Before
    public void setUp() {
        store = new FakeAttendanceStore();
        tokens = new TokenManager();
        now = T0;
        service = new AttendanceService(store, tokens, () -> now);
    }

    private CheckInRequest req(String token, String stuNo, String code) {
        return new CheckInRequest(token, stuNo, code, null);
    }

    @Test
    public void createSession_computesLateAfterAndAttachesTokens() {
        long id = service.createSession(FakeAttendanceStore.COURSE_ID, 10, SessionMode.WEB, true);
        assertEquals(T0, store.lastLateAfter - 10 * 60_000L);
        assertEquals(SessionMode.WEB, store.lastMode);
        assertTrue(store.lastDemo);
        assertEquals(id, tokens.getAttachedSessionId());
        assertEquals(T0 + SessionPolicy.CODE_TTL_MS, tokens.snapshot(id, T0).codeExpiresAt);

        long manual = service.createSession(FakeAttendanceStore.COURSE_ID, 0, null, false);
        assertEquals(SessionMode.MANUAL, store.lastMode);
        assertEquals(T0, store.lastLateAfter);
        assertEquals(manual, tokens.getAttachedSessionId());
    }

    @Test
    public void checkIn_badRequestsAreRejectedBeforeStore() {
        assertEquals(ResultCode.BAD_REQUEST, service.checkIn(null, Source.WEB).code);
        assertEquals(ResultCode.BAD_REQUEST, service.checkIn(req("a", "2023001", "123456"), Source.MANUAL).code);
        assertEquals(ResultCode.BAD_REQUEST, service.checkIn(req("abc", "2023001", "123456"), Source.WEB).code);
        assertEquals(ResultCode.BAD_REQUEST, service.checkIn(req(new String(new char[32]).replace('\0', 'a') + "0", "2023001", "123456"), Source.WEB).code);
        String token = service.enableWeb(SESSION_ID);
        String code = service.getRuntimeSnapshot(SESSION_ID).code;
        String badToken = "00000000000000000000000000000000";
        assertEquals(ResultCode.BAD_REQUEST, service.checkIn(req(token, "", code), Source.WEB).code);
        assertEquals(ResultCode.BAD_REQUEST, service.checkIn(req(token, "2023001", "12345"), Source.WEB).code);
        assertEquals(ResultCode.BAD_REQUEST, service.checkIn(req(token, "2023001", "12345a"), Source.WEB).code);
        assertEquals(ResultCode.INVALID_TOKEN, service.checkIn(req(badToken, "2023001", code), Source.WEB).code);
    }

    @Test
    public void webCheckIn_presentThenDuplicateThenLate() {
        String token = service.enableWeb(SESSION_ID);
        String code = service.getRuntimeSnapshot(SESSION_ID).code;

        CheckInResult first = service.checkIn(req(token, "2023001", code), Source.WEB);
        assertEquals(ResultCode.OK_PRESENT, first.code);
        assertEquals(Status.PRESENT, first.status);
        assertTrue(first.ok());

        CheckInResult dup = service.checkIn(req(token, "2023001", code), Source.WEB);
        assertEquals(ResultCode.ALREADY_CHECKED_IN, dup.code);
        assertEquals(Status.PRESENT, dup.status);
        assertTrue(dup.ok());

        now = FakeAttendanceStore.LATE_AFTER + 1;
        String lateCode = service.refreshCode(SESSION_ID);
        CheckInResult late = service.checkIn(req(token, "2023002", lateCode), Source.WEB);
        assertEquals(ResultCode.OK_LATE, late.code);
        assertEquals(Status.LATE, late.status);

        AttendanceRecord r1 = findRecord(SESSION_ID, "2023001");
        assertEquals(Status.PRESENT, r1.status);
        assertEquals(Source.WEB, r1.source);
        assertEquals(T0, r1.checkTime);
        AttendanceRecord r2 = findRecord(SESSION_ID, "2023002");
        assertEquals(Status.LATE, r2.status);
        assertEquals(Source.WEB, r2.source);
    }

    @Test
    public void webCheckIn_wrongCodeWrongRosterAndExpiredCode() {
        String token = service.enableWeb(SESSION_ID);
        String code = service.getRuntimeSnapshot(SESSION_ID).code;

        String wrong = code.equals("000000") ? "000001" : "000000";
        assertEquals(ResultCode.INVALID_CODE, service.checkIn(req(token, "2023001", wrong), Source.WEB).code);
        assertEquals(ResultCode.NOT_IN_ROSTER, service.checkIn(req(token, "9999999", code), Source.WEB).code);
        assertNull(store.node(SESSION_ID, "9999999"));

        now = T0 + SessionPolicy.CODE_TTL_MS;
        assertEquals(ResultCode.INVALID_CODE, service.checkIn(req(token, "2023001", code), Source.WEB).code);
        assertFalse(store.node(SESSION_ID, "2023001").source == Source.WEB);
        assertEquals(Source.NONE, store.node(SESSION_ID, "2023001").source);
    }

    @Test
    public void manualLockBlocksAutoCheckIn_andUnlockRestoresOnlyAbsentManual() {
        String token = service.enableWeb(SESSION_ID);
        String code = service.getRuntimeSnapshot(SESSION_ID).code;

        service.setManualStatus(SESSION_ID, 1L, Status.LEAVE);
        CheckInResult leave = service.checkIn(req(token, "2023001", code), Source.WEB);
        assertEquals(ResultCode.NEEDS_TEACHER, leave.code);
        assertEquals(Status.LEAVE, leave.status);
        service.unlockRecord(SESSION_ID, 1L);
        // 请假不是“撤销锁定”，解锁不应改变状态
        assertEquals(Status.LEAVE, store.node(SESSION_ID, "2023001").status);
        assertTrue(store.node(SESSION_ID, "2023001").manualLock);

        service.setManualStatus(SESSION_ID, 2L, Status.ABSENT);
        assertEquals(ResultCode.NEEDS_TEACHER, service.checkIn(req(token, "2023002", code), Source.WEB).code);
        service.unlockRecord(SESSION_ID, 2L);
        CheckInResult afterUnlock = service.checkIn(req(token, "2023002", code), Source.WEB);
        assertTrue(afterUnlock.ok());
        assertEquals(Status.PRESENT, afterUnlock.status);
    }

    @Test
    public void revokedManualAbsentRemainsLockedUntilUnlock() {
        String token = service.enableWeb(SESSION_ID);
        String code = service.getRuntimeSnapshot(SESSION_ID).code;

        service.setManualStatus(SESSION_ID, 1L, Status.PRESENT);
        AttendanceRecord before = findRecord(SESSION_ID, "2023001");
        assertTrue(before.manualLock);
        assertTrue(before.hasCheckTime());

        service.setManualStatus(SESSION_ID, 1L, Status.ABSENT);
        AttendanceRecord revoked = findRecord(SESSION_ID, "2023001");
        assertTrue(revoked.isRevokedLock());
        assertEquals(Source.MANUAL, revoked.source);
        assertFalse(service.checkIn(req(token, "2023001", code), Source.WEB).ok());
        assertEquals(ResultCode.NEEDS_TEACHER, service.checkIn(req(token, "2023001", code), Source.WEB).code);
    }

    @Test
    public void endSession_detachesAndRejectsFurtherWebOperations() {
        String token = service.enableWeb(SESSION_ID);
        String code = service.getRuntimeSnapshot(SESSION_ID).code;
        assertNotNull(service.getWebPageInfo(token));

        service.endSession(SESSION_ID);
        assertFalse(service.isWebEnabled(SESSION_ID));
        assertNull(service.getWebPageInfo(token));
        assertEquals(ResultCode.INVALID_TOKEN, service.checkIn(req(token, "2023001", code), Source.WEB).code);
        assertEquals(ResultCode.SESSION_CLOSED, service.mockAutoCheckIn(SESSION_ID, "2023001").code);

        try {
            service.enableWeb(SESSION_ID);
            throw new AssertionError("已结束场次不应允许开启 Web");
        } catch (IllegalStateException expected) {
        }
        try {
            service.refreshCode(SESSION_ID);
            throw new AssertionError("已结束场次不应允许刷新签到码");
        } catch (IllegalStateException expected) {
        }
        try {
            service.enableWeb(999L);
            throw new AssertionError("不存在的场次应抛异常");
        } catch (IllegalStateException expected) {
        }
    }

    @Test
    public void manualModeAndBleOnlyModeRejectWeb() {
        long manualId = service.createSession(FakeAttendanceStore.COURSE_ID, 10, SessionMode.MANUAL, false);
        try {
            service.enableWeb(manualId);
            throw new AssertionError("仅人工点名不应开启 Web");
        } catch (IllegalStateException expected) {
        }
        long bleId = service.createSession(FakeAttendanceStore.COURSE_ID, 10, SessionMode.BLE, false);
        try {
            service.enableWeb(bleId);
            throw new AssertionError("仅 BLE 不应开启 Web");
        } catch (IllegalStateException expected) {
        }
        long bothId = service.createSession(FakeAttendanceStore.COURSE_ID, 10, SessionMode.BOTH, false);
        assertTrue(service.enableWeb(bothId).matches("[0-9a-f]{32}"));
    }

    @Test
    public void mockAutoCheckIn_skipsTokenAndRespectsOngoingAndManualLock() {
        CheckInResult ok = service.mockAutoCheckIn(SESSION_ID, "2023001");
        assertEquals(ResultCode.OK_PRESENT, ok.code);
        assertEquals(Status.PRESENT, ok.status);
        assertEquals(Source.BLE, store.node(SESSION_ID, "2023001").source);

        assertEquals(ResultCode.ALREADY_CHECKED_IN, service.mockAutoCheckIn(SESSION_ID, "2023001").code);
        assertEquals(ResultCode.NOT_IN_ROSTER, service.mockAutoCheckIn(SESSION_ID, "9999999").code);
        assertEquals(ResultCode.BAD_REQUEST, service.mockAutoCheckIn(SESSION_ID, " ").code);

        service.setManualStatus(SESSION_ID, 2L, Status.LEAVE);
        assertEquals(ResultCode.NEEDS_TEACHER, service.mockAutoCheckIn(SESSION_ID, "2023002").code);
    }

    @Test
    public void bleToken_isSeparateFromWebToken() {
        String ble = tokens.enableBle(SESSION_ID, now);
        String code = service.getRuntimeSnapshot(SESSION_ID).code;
        String web = service.enableWeb(SESSION_ID);

        long bleSession = tokens.sessionIdForBleToken(ble);
        assertEquals(SESSION_ID, bleSession);
        CheckInResult bleResult = service.checkIn(
                new CheckInRequest(ble, "2023001", code, "req-1"), Source.BLE);
        assertEquals(ResultCode.OK_PRESENT, bleResult.code);
        assertEquals(Source.BLE, findRecord(SESSION_ID, "2023001").source);

        // Web 令牌不能用于 BLE 入口（除非两者恰好相同，此时只验证 BLE 令牌被拒绝用于 Web）
        if (!web.equals(ble)) {
            assertEquals(ResultCode.INVALID_TOKEN,
                    service.checkIn(new CheckInRequest(web, "2023002", code, null), Source.BLE).code);
            assertEquals(ResultCode.INVALID_TOKEN,
                    service.checkIn(new CheckInRequest(ble, "2023002", code, null), Source.WEB).code);
        }
    }

    @Test
    public void statsUseSnapshotsAndOnlyCountFinishedNonDemoSessions() {
        service.enableWeb(SESSION_ID);
        String code = service.getRuntimeSnapshot(SESSION_ID).code;
        assertEquals(ResultCode.OK_PRESENT, service.checkIn(req(service.getRuntimeSnapshot(SESSION_ID).webToken, "2023001", code), Source.WEB).code);
        service.setManualStatus(SESSION_ID, 2L, Status.LEAVE);

        SessionStat ongoingStat = service.getSessionStat(SESSION_ID);
        assertEquals(3, ongoingStat.total);
        assertEquals(1, ongoingStat.present);
        assertEquals(1, ongoingStat.leave);
        assertEquals(1, ongoingStat.absent);

        service.endSession(SESSION_ID);
        now += 60_000L;
        long demoId = service.createSession(FakeAttendanceStore.COURSE_ID, 10, SessionMode.WEB, true);
        service.mockAutoCheckIn(demoId, "2023003");
        service.endSession(demoId);
        now += 60_000L;
        long secondId = service.createSession(FakeAttendanceStore.COURSE_ID, 10, SessionMode.WEB, false);
        now = FakeAttendanceStore.LATE_AFTER + 500_000L + 60_000L;
        service.mockAutoCheckIn(secondId, "2023001");
        service.endSession(secondId);

        // 演示场次被排除，只累计两场已结束非演示场次
        StudentStat stat1 = null;
        for (StudentStat s : service.getCourseStudentStats(FakeAttendanceStore.COURSE_ID)) {
            if ("2023001".equals(s.stuNo)) {
                stat1 = s;
            }
        }
        assertNotNull(stat1);
        assertEquals(2, stat1.totalSessions);
        assertEquals(2, stat1.actual);
        assertEquals(100.0, stat1.rate(), 0.0001);
    }

    private AttendanceRecord findRecord(long sessionId, String stuNo) {
        for (AttendanceRecord r : service.listRecords(sessionId)) {
            if (stuNo.equals(r.stuNoSnapshot)) {
                return r;
            }
        }
        throw new AssertionError("记录不存在: " + stuNo);
    }
}