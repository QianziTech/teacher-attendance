package com.qtzero.attendance.ble;

import com.qtzero.attendance.ble.GattProtocol.ProtocolException;
import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.CheckInRequest;
import com.qtzero.attendance.domain.CheckInResult;
import com.qtzero.attendance.domain.FakeAttendanceStore;
import com.qtzero.attendance.domain.FakeTime;
import com.qtzero.attendance.domain.ResultCode;
import com.qtzero.attendance.domain.SessionMode;
import com.qtzero.attendance.domain.Source;
import com.qtzero.attendance.domain.Status;
import com.qtzero.attendance.domain.TokenManager;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class BleConnectionHubTest {
    private static final long ASSEMBLE_TIMEOUT_MS = 10_000L;

    private FakeAttendanceStore store;
    private AttendanceService service;
    private FakeTime time;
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
    }

    private static final class ManualExecutor implements Executor {
        private final List<Runnable> tasks = new ArrayList<>();

        @Override
        public void execute(Runnable command) {
            tasks.add(command);
        }

        void runAll() {
            List<Runnable> pending = new ArrayList<>(tasks);
            tasks.clear();
            for (Runnable task : pending) {
                task.run();
            }
        }
    }

    private BleConnectionHub hub(Executor executor) {
        final byte[] tokenBytes = GattProtocol.hexToBytes(bleToken);
        return new BleConnectionHub(new BleCheckInProcessor(service, time), time, executor,
                () -> tokenBytes, ASSEMBLE_TIMEOUT_MS);
    }

    private String json(String stuNo, String requestId) {
        return MockBleClient.buildRequestJson(bleToken, stuNo, code, requestId);
    }

    private static void submitFrames(BleConnectionHub hub, String connectionId, String json)
            throws ProtocolException {
        for (byte[] frame : MockBleClient.frames(json)) {
            hub.onFrame(connectionId, frame);
        }
    }

    private static GattProtocol.ResultFrame read(BleConnectionHub hub, String connectionId)
            throws ProtocolException {
        return GattProtocol.decodeResultFrame(hub.readResult(connectionId));
    }

    @Test
    public void fullFlowReturnsFinalResultAndWritesBleSource() throws Exception {
        BleConnectionHub hub = hub(Runnable::run);
        MockBleClient.MockResult result = MockBleClient.submit(hub, "dev-1", json("2023001", "req-1"));

        assertEquals(GattProtocol.STATE_FINAL, result.state);
        assertEquals(GattProtocol.RESULT_OK_PRESENT, result.resultCode);
        assertEquals(GattProtocol.STATUS_PRESENT, result.status);
        assertEquals(1, result.requestSeq);
        assertEquals(Source.BLE, store.node(sessionId, "2023001").source);
        assertEquals(Status.PRESENT, store.node(sessionId, "2023001").status);
    }

    @Test
    public void resultStaysPendingUntilDatabaseCommit() throws Exception {
        ManualExecutor executor = new ManualExecutor();
        BleConnectionHub hub = hub(executor);
        hub.open("dev-1");
        submitFrames(hub, "dev-1", json("2023001", "req-1"));

        GattProtocol.ResultFrame pending = read(hub, "dev-1");
        assertEquals(GattProtocol.STATE_PENDING, pending.state);
        assertEquals(1, pending.requestSeq);
        assertEquals(1, hub.pendingCount());
        assertEquals(Status.ABSENT, store.node(sessionId, "2023001").status);

        executor.runAll();

        GattProtocol.ResultFrame done = read(hub, "dev-1");
        assertEquals(GattProtocol.STATE_FINAL, done.state);
        assertEquals(GattProtocol.RESULT_OK_PRESENT, done.resultCode);
        assertEquals(0, hub.pendingCount());
        assertEquals(Status.PRESENT, store.node(sessionId, "2023001").status);
    }

    @Test
    public void rejectsSecondRequestWhileFirstIsPending() throws Exception {
        ManualExecutor executor = new ManualExecutor();
        BleConnectionHub hub = hub(executor);
        hub.open("dev-1");
        submitFrames(hub, "dev-1", json("2023001", "req-1"));

        byte[] firstFrameOfSecond = MockBleClient.frames(json("2023002", "req-2")).get(0);
        try {
            hub.onFrame("dev-1", firstFrameOfSecond);
            fail("同一连接只允许一个未完成请求");
        } catch (ProtocolException e) {
            assertEquals(ProtocolException.Reason.BUSY, e.reason);
        }
        assertEquals(GattProtocol.STATE_PENDING, read(hub, "dev-1").state);

        executor.runAll();
        assertEquals(GattProtocol.RESULT_OK_PRESENT, read(hub, "dev-1").resultCode);
        assertEquals(Status.ABSENT, store.node(sessionId, "2023002").status);
    }

    @Test
    public void protocolErrorIsRejectedAndReportedInResultFrame() throws Exception {
        BleConnectionHub hub = hub(Runnable::run);
        hub.open("dev-1");
        try {
            hub.onFrame("dev-1", new byte[]{1, 0});
            fail("长度不足的帧应当被拒绝");
        } catch (ProtocolException e) {
            assertEquals(ProtocolException.Reason.TOO_SHORT, e.reason);
        }
        GattProtocol.ResultFrame frame = read(hub, "dev-1");
        assertEquals(GattProtocol.STATE_FINAL, frame.state);
        assertEquals(GattProtocol.RESULT_BAD_REQUEST, frame.resultCode);
    }

    @Test
    public void unknownConnectionAndShutdownAreRejected() throws Exception {
        BleConnectionHub hub = hub(Runnable::run);
        byte[] frame = MockBleClient.frames(json("2023001", "req-1")).get(0);
        try {
            hub.onFrame("ghost", frame);
            fail("未登记的连接应当被拒绝");
        } catch (ProtocolException e) {
            assertEquals(ProtocolException.Reason.CLOSED, e.reason);
        }

        hub.open("dev-1");
        assertEquals(1, hub.connectionCount());
        hub.shutdown();
        try {
            hub.onFrame("dev-1", frame);
            fail("入口关闭后应当拒绝一切帧");
        } catch (ProtocolException e) {
            assertEquals(ProtocolException.Reason.CLOSED, e.reason);
        }
        assertEquals(0, hub.connectionCount());
        assertEquals(GattProtocol.STATE_IDLE, read(hub, "dev-1").state);
    }

    @Test
    public void sessionTokenReadReflectsEntryState() {
        BleConnectionHub hub = hub(Runnable::run);
        assertArrayEquals(GattProtocol.hexToBytes(bleToken), hub.readSessionToken());

        BleConnectionHub closed = new BleConnectionHub(new BleCheckInProcessor(service, time), time,
                Runnable::run, () -> null, ASSEMBLE_TIMEOUT_MS);
        assertEquals(0, closed.readSessionToken().length);
    }

    @Test
    public void replayAndCrossEntrySubmissionAreDeduplicated() throws Exception {
        BleConnectionHub hub = hub(Runnable::run);
        String request = json("2023001", "req-1");
        hub.open("dev-1");
        submitFrames(hub, "dev-1", request);
        assertEquals(GattProtocol.RESULT_OK_PRESENT, read(hub, "dev-1").resultCode);

        // 同一连接重放同一请求：序号递增，结果为已签到且不覆盖原记录
        submitFrames(hub, "dev-1", request);
        GattProtocol.ResultFrame replay = read(hub, "dev-1");
        assertEquals(GattProtocol.RESULT_ALREADY, replay.resultCode);
        assertEquals(2, replay.requestSeq);

        String webToken = service.enableWeb(sessionId);
        CheckInResult web = service.checkIn(new CheckInRequest(webToken, "2023001", code, null), Source.WEB);
        assertEquals(ResultCode.ALREADY_CHECKED_IN, web.code);
        assertEquals(Source.BLE, store.node(sessionId, "2023001").source);
    }

    @Test
    public void thirtyConcurrentRequestsKeepExactlyOneFirstSuccessPerStudent() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        final BleConnectionHub hub = hub(pool);
        String[] stuNos = {"2023001", "2023002", "2023003"};
        int[] counts = {12, 10, 8};
        final int total = 30;
        final int[] results = new int[total];
        final String[] owners = new String[total];
        int index = 0;
        for (int s = 0; s < stuNos.length; s++) {
            for (int i = 0; i < counts[s]; i++) {
                owners[index++] = stuNos[s];
            }
        }

        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(total);
        for (int i = 0; i < total; i++) {
            final int slot = i;
            final String connectionId = "dev-" + slot;
            new Thread(() -> {
                try {
                    start.await();
                    hub.open(connectionId);
                    submitFrames(hub, connectionId, json(owners[slot], "req-" + slot));
                    long deadline = System.currentTimeMillis() + 5_000L;
                    int resultCode = -1;
                    while (System.currentTimeMillis() < deadline) {
                        GattProtocol.ResultFrame frame = read(hub, connectionId);
                        if (frame.state == GattProtocol.STATE_FINAL) {
                            resultCode = frame.resultCode;
                            break;
                        }
                        Thread.sleep(2L);
                    }
                    results[slot] = resultCode;
                } catch (Exception e) {
                    results[slot] = -2;
                } finally {
                    done.countDown();
                }
            }).start();
        }
        start.countDown();
        assertTrue(done.await(30, TimeUnit.SECONDS));
        pool.shutdownNow();

        int firstSuccess = 0;
        int already = 0;
        for (int result : results) {
            if (result == GattProtocol.RESULT_OK_PRESENT) {
                firstSuccess++;
            } else if (result == GattProtocol.RESULT_ALREADY) {
                already++;
            } else {
                fail("意外结果码 " + result);
            }
        }
        assertEquals(3, firstSuccess);
        assertEquals(total - 3, already);
        for (String stuNo : stuNos) {
            assertEquals(Status.PRESENT, store.node(sessionId, stuNo).status);
            assertEquals(Source.BLE, store.node(sessionId, stuNo).source);
        }
    }
}
