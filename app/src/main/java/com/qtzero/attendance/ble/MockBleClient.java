package com.qtzero.attendance.ble;

import com.qtzero.attendance.ble.GattProtocol.ProtocolException;
import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.TimeProvider;
import com.qtzero.attendance.web.MiniJson;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * 模拟 GATT 客户端（纯 Java）：把 CHECKIN JSON 拆帧、按序写入 hub 并读取结果帧。
 *
 * <p>用于没有 BLE 外设真机时验证帧协议、令牌校验与统一业务层；不替代真机验收。
 */
public final class MockBleClient {
    private MockBleClient() {
    }

    public static final class MockResult {
        public final int requestSeq;
        public final int state;
        public final int resultCode;
        public final int status;

        MockResult(int requestSeq, int state, int resultCode, int status) {
            this.requestSeq = requestSeq;
            this.state = state;
            this.resultCode = resultCode;
            this.status = status;
        }
    }

    public static String buildRequestJson(String token, String stuNo, String code, String requestId) {
        return "{\"token\":" + MiniJson.quote(token)
                + ",\"stuNo\":" + MiniJson.quote(stuNo)
                + ",\"code\":" + MiniJson.quote(code)
                + ",\"requestId\":" + MiniJson.quote(requestId) + "}";
    }

    public static List<byte[]> frames(String json) {
        return GattProtocol.split(json.getBytes(StandardCharsets.UTF_8));
    }

    /** 按序写入全部帧并读取一次结果帧（hub 使用同步执行器时即为终态）。 */
    public static MockResult submit(BleConnectionHub hub, String connectionId, String json)
            throws ProtocolException {
        hub.open(connectionId);
        for (byte[] frame : frames(json)) {
            hub.onFrame(connectionId, frame);
        }
        GattProtocol.ResultFrame result = GattProtocol.decodeResultFrame(hub.readResult(connectionId));
        hub.close(connectionId);
        return new MockResult(result.requestSeq, result.state, result.resultCode, result.status);
    }

    /**
     * 用一次性 hub 走完整帧协议：拆帧 → 按序写入 → 业务处理 → 读结果帧。
     * 令牌由调用方给出（真实入口令牌或仅为模拟而生成的内存令牌）。
     */
    public static MockResult simulate(AttendanceService service, TimeProvider time, Executor executor,
                                      String bleToken, String stuNo, String code, String requestId)
            throws ProtocolException {
        BleCheckInProcessor processor = new BleCheckInProcessor(service, time);
        final byte[] tokenBytes = GattProtocol.hexToBytes(bleToken);
        BleConnectionHub hub = new BleConnectionHub(processor, time, executor, () -> tokenBytes,
                GattProtocol.DEFAULT_ASSEMBLE_TIMEOUT_MS);
        return submit(hub, "mock", buildRequestJson(bleToken, stuNo, code, requestId));
    }

    public static String describe(int resultCode) {
        switch (resultCode) {
            case GattProtocol.RESULT_OK_PRESENT:
                return "签到成功";
            case GattProtocol.RESULT_OK_LATE:
                return "签到成功（迟到）";
            case GattProtocol.RESULT_ALREADY:
                return "您已完成签到，无需重复提交";
            case GattProtocol.RESULT_NEEDS_TEACHER:
                return "该学生状态需由教师处理，请联系教师";
            case GattProtocol.RESULT_INVALID_CREDENTIALS:
                return "签到码或学号不匹配，请核对后重试";
            case GattProtocol.RESULT_ENTRY_CLOSED:
                return "当前签到入口已关闭或已过期";
            case GattProtocol.RESULT_RATE_LIMITED:
                return "提交过于频繁，请稍后重试";
            case GattProtocol.RESULT_BAD_REQUEST:
                return "请求格式不正确";
            case GattProtocol.RESULT_BUSY:
                return "上一条请求尚未完成，请稍后重试";
            case GattProtocol.RESULT_DB_ERROR:
            default:
                return "签到服务暂时不可用，请稍后重试";
        }
    }
}
