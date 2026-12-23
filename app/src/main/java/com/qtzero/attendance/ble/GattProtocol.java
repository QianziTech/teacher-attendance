package com.qtzero.attendance.ble;

import java.util.ArrayList;
import java.util.List;

/**
 * 路线 A 最小 GATT 帧协议（纯 Java，无 Android 依赖，可在 JVM 单测）。
 *
 * <p>请求帧（写入 CHECKIN 特征）：4 字节帧头 + 最多 16 字节负载。
 * <pre>
 * [0] version = 1
 * [1] seq     = 当前帧序号，从 0 递增
 * [2] total   = 本次请求总帧数（1～16）
 * [3] len     = 本帧有效负载长度（1～16；非末帧必须为 16）
 * </pre>
 * 重组后负载上限 256 字节；同一连接同一时间只允许一个未完成请求。
 *
 * <p>结果帧（读取 RESULT 特征，固定 6 字节）：
 * <pre>
 * [0] version     = 1
 * [1] requestSeq  = 服务端为该连接分配的请求序号（1 起，回绕；0 表示尚无请求）
 * [2] state       = 0 空闲 / 1 处理中 / 2 终态
 * [3] resultCode  = 见 RESULT_* 常量
 * [4] status      = 0 无 / 1 present / 2 late
 * [5] reserved    = 0
 * </pre>
 *
 * <p>SESSION 特征返回 16 字节原始令牌；入口关闭时返回 0 字节。
 */
public final class GattProtocol {
    public static final int VERSION = 1;
    public static final int HEADER_SIZE = 4;
    public static final int MAX_FRAME_PAYLOAD = 16;
    public static final int MAX_TOTAL_PAYLOAD = 256;
    public static final int MAX_FRAME_COUNT = MAX_TOTAL_PAYLOAD / MAX_FRAME_PAYLOAD;
    public static final int SESSION_TOKEN_BYTES = 16;
    public static final int RESULT_FRAME_SIZE = 6;
    public static final long DEFAULT_ASSEMBLE_TIMEOUT_MS = 10_000L;

    public static final int STATE_IDLE = 0;
    public static final int STATE_PENDING = 1;
    public static final int STATE_FINAL = 2;

    public static final int RESULT_NONE = 0;
    public static final int RESULT_OK_PRESENT = 1;
    public static final int RESULT_OK_LATE = 2;
    public static final int RESULT_ALREADY = 3;
    public static final int RESULT_NEEDS_TEACHER = 4;
    public static final int RESULT_INVALID_CREDENTIALS = 5;
    public static final int RESULT_ENTRY_CLOSED = 6;
    public static final int RESULT_RATE_LIMITED = 7;
    public static final int RESULT_BAD_REQUEST = 8;
    public static final int RESULT_BUSY = 9;
    public static final int RESULT_DB_ERROR = 10;

    public static final int STATUS_NONE = 0;
    public static final int STATUS_PRESENT = 1;
    public static final int STATUS_LATE = 2;

    private GattProtocol() {
    }

    public static final class ProtocolException extends Exception {
        public enum Reason {
            TOO_SHORT,
            BAD_VERSION,
            BAD_TOTAL,
            BAD_LENGTH,
            OUT_OF_ORDER,
            TOO_LARGE,
            TIMEOUT,
            BUSY,
            CLOSED
        }

        public final Reason reason;

        public ProtocolException(Reason reason, String message) {
            super(message);
            this.reason = reason;
        }
    }

    public static final class Frame {
        public final int version;
        public final int seq;
        public final int total;
        public final int len;
        public final byte[] payload;

        Frame(int version, int seq, int total, int len, byte[] payload) {
            this.version = version;
            this.seq = seq;
            this.total = total;
            this.len = len;
            this.payload = payload;
        }
    }

    public static final class ResultFrame {
        public final int version;
        public final int requestSeq;
        public final int state;
        public final int resultCode;
        public final int status;

        ResultFrame(int version, int requestSeq, int state, int resultCode, int status) {
            this.version = version;
            this.requestSeq = requestSeq;
            this.state = state;
            this.resultCode = resultCode;
            this.status = status;
        }
    }

    /**
     * 解析并校验单个请求帧；长度必须与帧头声明完全一致，不接受尾随字节。
     */
    public static Frame parseFrame(byte[] data) throws ProtocolException {
        if (data == null || data.length < HEADER_SIZE) {
            throw new ProtocolException(ProtocolException.Reason.TOO_SHORT, "帧长度不足 4 字节帧头");
        }
        int version = data[0] & 0xFF;
        int seq = data[1] & 0xFF;
        int total = data[2] & 0xFF;
        int len = data[3] & 0xFF;
        if (version != VERSION) {
            throw new ProtocolException(ProtocolException.Reason.BAD_VERSION, "不支持的协议版本 " + version);
        }
        if (total < 1 || total > MAX_FRAME_COUNT) {
            throw new ProtocolException(ProtocolException.Reason.BAD_TOTAL, "总帧数超出 1～" + MAX_FRAME_COUNT);
        }
        if (seq >= total) {
            throw new ProtocolException(ProtocolException.Reason.OUT_OF_ORDER, "帧序号超出总帧数");
        }
        if (len < 1 || len > MAX_FRAME_PAYLOAD) {
            throw new ProtocolException(ProtocolException.Reason.BAD_LENGTH, "单帧负载长度超出 1～" + MAX_FRAME_PAYLOAD);
        }
        if (data.length != HEADER_SIZE + len) {
            throw new ProtocolException(ProtocolException.Reason.BAD_LENGTH, "帧长度与帧头声明不一致");
        }
        if (seq < total - 1 && len != MAX_FRAME_PAYLOAD) {
            throw new ProtocolException(ProtocolException.Reason.BAD_LENGTH, "非末帧负载必须为 16 字节");
        }
        byte[] payload = new byte[len];
        System.arraycopy(data, HEADER_SIZE, payload, 0, len);
        return new Frame(version, seq, total, len, payload);
    }

    /**
     * 把完整负载拆成按序写入的帧序列（客户端与模拟客户端使用）。
     */
    public static List<byte[]> split(byte[] payload) {
        if (payload == null || payload.length == 0) {
            throw new IllegalArgumentException("负载不能为空");
        }
        if (payload.length > MAX_TOTAL_PAYLOAD) {
            throw new IllegalArgumentException("负载超过 " + MAX_TOTAL_PAYLOAD + " 字节上限");
        }
        int total = (payload.length + MAX_FRAME_PAYLOAD - 1) / MAX_FRAME_PAYLOAD;
        List<byte[]> frames = new ArrayList<>(total);
        for (int seq = 0; seq < total; seq++) {
            int offset = seq * MAX_FRAME_PAYLOAD;
            int len = Math.min(MAX_FRAME_PAYLOAD, payload.length - offset);
            byte[] frame = new byte[HEADER_SIZE + len];
            frame[0] = (byte) VERSION;
            frame[1] = (byte) seq;
            frame[2] = (byte) total;
            frame[3] = (byte) len;
            System.arraycopy(payload, offset, frame, HEADER_SIZE, len);
            frames.add(frame);
        }
        return frames;
    }

    public static byte[] encodeResultFrame(int requestSeq, int state, int resultCode, int status) {
        byte[] out = new byte[RESULT_FRAME_SIZE];
        out[0] = (byte) VERSION;
        out[1] = (byte) (requestSeq & 0xFF);
        out[2] = (byte) (state & 0xFF);
        out[3] = (byte) (resultCode & 0xFF);
        out[4] = (byte) (status & 0xFF);
        out[5] = 0;
        return out;
    }

    public static byte[] idleResultFrame() {
        return encodeResultFrame(0, STATE_IDLE, RESULT_NONE, STATUS_NONE);
    }

    public static ResultFrame decodeResultFrame(byte[] data) throws ProtocolException {
        if (data == null || data.length != RESULT_FRAME_SIZE) {
            throw new ProtocolException(ProtocolException.Reason.BAD_LENGTH, "结果帧必须为 6 字节");
        }
        int version = data[0] & 0xFF;
        if (version != VERSION) {
            throw new ProtocolException(ProtocolException.Reason.BAD_VERSION, "不支持的结果帧版本 " + version);
        }
        return new ResultFrame(version, data[1] & 0xFF, data[2] & 0xFF, data[3] & 0xFF, data[4] & 0xFF);
    }

    /** 32 位小写十六进制令牌转 16 字节原始令牌。 */
    public static byte[] hexToBytes(String hex) {
        if (hex == null || hex.length() != SESSION_TOKEN_BYTES * 2) {
            throw new IllegalArgumentException("令牌必须为 32 位十六进制");
        }
        byte[] out = new byte[SESSION_TOKEN_BYTES];
        for (int i = 0; i < out.length; i++) {
            int hi = hexValue(hex.charAt(i * 2));
            int lo = hexValue(hex.charAt(i * 2 + 1));
            if (hi < 0 || lo < 0) {
                throw new IllegalArgumentException("令牌包含非十六进制字符");
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    private static int hexValue(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }
}
