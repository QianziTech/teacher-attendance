package com.qtzero.attendance.ble;

import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.FakeAttendanceStore;
import com.qtzero.attendance.domain.FakeTime;
import com.qtzero.attendance.domain.SessionMode;
import com.qtzero.attendance.domain.Source;
import com.qtzero.attendance.domain.Status;
import com.qtzero.attendance.domain.TokenManager;

import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;

public class BleCheckInProcessorTest {
    private FakeAttendanceStore store;
    private AttendanceService service;
    private FakeTime time;
    private BleCheckInProcessor processor;
    private long sessionId;
    private String bleToken;
    private String code;

    @Before
    public void setUp() {
        store = new FakeAttendanceStore();
        time = new FakeTime(FakeAttendanceStore.START);
        service = new AttendanceService(store, new TokenManager(), time);
        sessionId = service.createSession(FakeAttendanceStore.COURSE_ID, 10, SessionMode.BOTH, false);
        bleToken = service.enableBle(sessionId);
        code = service.getRuntimeSnapshot(sessionId).code;
        processor = new BleCheckInProcessor(service, time);
    }

    private BleCheckInProcessor.Outcome process(String json) {
        return processor.process(json.getBytes(StandardCharsets.UTF_8), "dev-1");
    }

    private BleCheckInProcessor.Outcome process(String token, String stuNo, String code, String requestId) {
        return process(MockBleClient.buildRequestJson(token, stuNo, code, requestId));
    }

    @Test
    public void validRequestChecksInAsPresentWithBleSource() {
        BleCheckInProcessor.Outcome outcome = process(bleToken, "2023001", code, "req-1");
        assertEquals(GattProtocol.RESULT_OK_PRESENT, outcome.resultCode);
        assertEquals(GattProtocol.STATUS_PRESENT, outcome.status);

        FakeAttendanceStore.Node node = store.node(sessionId, "2023001");
        assertEquals(Status.PRESENT, node.status);
        assertEquals(Source.BLE, node.source);
    }

    @Test
    public void lateAfterBoundaryIsLate() {
        time.set(FakeAttendanceStore.LATE_AFTER + 1);
        String lateCode = service.refreshCode(sessionId);
        BleCheckInProcessor.Outcome outcome = process(bleToken, "2023002", lateCode, "req-late");
        assertEquals(GattProtocol.RESULT_OK_LATE, outcome.resultCode);
        assertEquals(GattProtocol.STATUS_LATE, outcome.status);
    }

    @Test
    public void duplicateRequestIsIdempotent() {
        assertEquals(GattProtocol.RESULT_OK_PRESENT,
                process(bleToken, "2023001", code, "req-1").resultCode);
        BleCheckInProcessor.Outcome replay = process(bleToken, "2023001", code, "req-1");
        assertEquals(GattProtocol.RESULT_ALREADY, replay.resultCode);
        assertEquals(GattProtocol.STATUS_PRESENT, replay.status);
        assertEquals(Source.BLE, store.node(sessionId, "2023001").source);
    }

    @Test
    public void wrongCodeOrUnknownStudentShareInvalidCredentials() {
        String wrongCode = code.endsWith("0") ? "000001" : "000000";
        assertEquals(GattProtocol.RESULT_INVALID_CREDENTIALS,
                process(bleToken, "2023001", wrongCode, "req-1").resultCode);
        assertEquals(GattProtocol.RESULT_INVALID_CREDENTIALS,
                process(bleToken, "9999999", code, "req-2").resultCode);
        assertEquals(Status.ABSENT, store.node(sessionId, "2023001").status);
    }

    @Test
    public void webTokenIsRejectedOnBleEntry() {
        String webToken = service.enableWeb(sessionId);
        assertEquals(GattProtocol.RESULT_ENTRY_CLOSED,
                process(webToken, "2023001", code, "req-1").resultCode);
    }

    @Test
    public void entryClosedAfterDisable() {
        service.disableBle();
        assertEquals(GattProtocol.RESULT_ENTRY_CLOSED,
                process(bleToken, "2023001", code, "req-1").resultCode);
    }

    @Test
    public void malformedPayloadsAreBadRequest() {
        String valid = MockBleClient.buildRequestJson(bleToken, "2023001", code, "req-1");
        // 缺字段
        assertEquals(GattProtocol.RESULT_BAD_REQUEST,
                process("{\"token\":\"" + bleToken + "\",\"stuNo\":\"2023001\",\"code\":\"" + code + "\"}").resultCode);
        // 多余字段
        assertEquals(GattProtocol.RESULT_BAD_REQUEST,
                process(valid.substring(0, valid.length() - 1) + ",\"extra\":\"1\"}").resultCode);
        // 重复字段
        assertEquals(GattProtocol.RESULT_BAD_REQUEST,
                process(valid.substring(0, valid.length() - 1) + ",\"code\":\"" + code + "\"}").resultCode);
        // 非字符串值
        assertEquals(GattProtocol.RESULT_BAD_REQUEST,
                process("{\"token\":\"" + bleToken + "\",\"stuNo\":1,\"code\":\"" + code + "\",\"requestId\":\"r\"}").resultCode);
        // 非法 JSON
        assertEquals(GattProtocol.RESULT_BAD_REQUEST, process("not-json").resultCode);
        // 令牌、签到码、学号、requestId 格式
        assertEquals(GattProtocol.RESULT_BAD_REQUEST, process("short", "2023001", code, "req-1").resultCode);
        assertEquals(GattProtocol.RESULT_BAD_REQUEST, process(bleToken, "", code, "req-1").resultCode);
        assertEquals(GattProtocol.RESULT_BAD_REQUEST, process(bleToken, "2023001", "12345", "req-1").resultCode);
        assertEquals(GattProtocol.RESULT_BAD_REQUEST, process(bleToken, "2023001", "12345a", "req-1").resultCode);
        assertEquals(GattProtocol.RESULT_BAD_REQUEST, process(bleToken, "2023001", code, "").resultCode);
        String longRequestId = new String(new char[37]).replace('\0', 'x');
        assertEquals(GattProtocol.RESULT_BAD_REQUEST, process(bleToken, "2023001", code, longRequestId).resultCode);
        // 空负载
        assertEquals(GattProtocol.RESULT_BAD_REQUEST, processor.process(new byte[0], "dev-1").resultCode);
    }

    @Test
    public void manualLockNeedsTeacher() {
        service.setManualStatus(sessionId, 1L, Status.LEAVE);
        BleCheckInProcessor.Outcome outcome = process(bleToken, "2023001", code, "req-1");
        assertEquals(GattProtocol.RESULT_NEEDS_TEACHER, outcome.resultCode);
        assertEquals(Status.LEAVE, store.node(sessionId, "2023001").status);
        assertEquals(Source.MANUAL, store.node(sessionId, "2023001").source);
    }

    @Test
    public void perStudentRateLimit() {
        assertEquals(GattProtocol.RESULT_OK_PRESENT,
                process(bleToken, "2023001", code, "req-0").resultCode);
        for (int i = 1; i < BleCheckInProcessor.MAX_STUDENT_REQUESTS_PER_MIN; i++) {
            assertEquals(GattProtocol.RESULT_ALREADY,
                    process(bleToken, "2023001", code, "req-" + i).resultCode);
        }
        // 同一学号窗口内第 13 次被限流，且不改变记录
        assertEquals(GattProtocol.RESULT_RATE_LIMITED,
                process(bleToken, "2023001", code, "req-over").resultCode);
        // 其他学号不受影响
        assertEquals(GattProtocol.RESULT_OK_PRESENT,
                process(bleToken, "2023002", code, "req-other").resultCode);
        // 窗口滑过后恢复
        time.advance(60_001L);
        assertEquals(GattProtocol.RESULT_ALREADY,
                process(bleToken, "2023001", code, "req-after").resultCode);
    }

    @Test
    public void databaseFailureReturnsDbError() {
        store.throwOnAutoCheckIn = true;
        assertEquals(GattProtocol.RESULT_DB_ERROR,
                process(bleToken, "2023001", code, "req-1").resultCode);
    }
}
