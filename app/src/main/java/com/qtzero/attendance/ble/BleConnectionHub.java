package com.qtzero.attendance.ble;

import com.qtzero.attendance.ble.GattProtocol.ProtocolException;
import com.qtzero.attendance.domain.TimeProvider;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * 路线 A 连接上下文中心（纯 Java）：按连接维护分片重组、唯一未完成请求与结果帧。
 *
 * <p>GATT 服务端只负责把读写回调转发到本类；业务在 {@code executor} 上异步处理，
 * RESULT 特征在数据库提交完成后才返回终态，通讯层 ACK 不等于签到成功。
 */
public final class BleConnectionHub {
    public interface TokenSupplier {
        /** 当前 BLE 入口的 16 字节原始令牌；入口关闭时返回 null 或空数组。 */
        byte[] currentSessionToken();
    }

    private static final class Context {
        final FrameAssembler assembler;
        boolean busy;
        int requestSeq;
        byte[] resultFrame = GattProtocol.idleResultFrame();

        Context(long assembleTimeoutMs) {
            this.assembler = new FrameAssembler(assembleTimeoutMs);
        }
    }

    private final BleCheckInProcessor processor;
    private final TimeProvider time;
    private final Executor executor;
    private final TokenSupplier tokens;
    private final long assembleTimeoutMs;
    private final Map<String, Context> contexts = new HashMap<>();
    private boolean closed;

    public BleConnectionHub(BleCheckInProcessor processor, TimeProvider time, Executor executor,
                            TokenSupplier tokens, long assembleTimeoutMs) {
        if (processor == null || time == null || executor == null || tokens == null) {
            throw new IllegalArgumentException("processor/time/executor/tokens 不能为空");
        }
        this.processor = processor;
        this.time = time;
        this.executor = executor;
        this.tokens = tokens;
        this.assembleTimeoutMs = assembleTimeoutMs <= 0L
                ? GattProtocol.DEFAULT_ASSEMBLE_TIMEOUT_MS : assembleTimeoutMs;
    }

    public synchronized void open(String connectionId) {
        if (connectionId == null || connectionId.isEmpty() || closed) {
            return;
        }
        contexts.put(connectionId, new Context(assembleTimeoutMs));
    }

    public synchronized void close(String connectionId) {
        if (connectionId != null) {
            contexts.remove(connectionId);
        }
    }

    /** 入口停止或场次结束时清空全部连接上下文；之后到达的帧一律拒绝。 */
    public synchronized void shutdown() {
        closed = true;
        contexts.clear();
    }

    public synchronized boolean isClosed() {
        return closed;
    }

    public synchronized int connectionCount() {
        return contexts.size();
    }

    public synchronized int pendingCount() {
        int count = 0;
        for (Context c : contexts.values()) {
            if (c.busy) {
                count++;
            }
        }
        return count;
    }

    public synchronized byte[] readSessionToken() {
        byte[] token = tokens.currentSessionToken();
        if (token == null || token.length != GattProtocol.SESSION_TOKEN_BYTES) {
            return new byte[0];
        }
        return token.clone();
    }

    public synchronized byte[] readResult(String connectionId) {
        Context c = contexts.get(connectionId);
        if (c == null) {
            return GattProtocol.idleResultFrame();
        }
        return c.resultFrame.clone();
    }

    /**
     * 接收一帧；收齐后提交业务处理（异步）。协议错误抛出 {@link ProtocolException}，
     * 调用方据此回应 GATT 写入失败，并不会改动已有的未完成请求。
     */
    public synchronized void onFrame(String connectionId, byte[] frame) throws ProtocolException {
        if (closed) {
            throw new ProtocolException(ProtocolException.Reason.CLOSED, "蓝牙入口已关闭");
        }
        Context c = contexts.get(connectionId);
        if (c == null) {
            throw new ProtocolException(ProtocolException.Reason.CLOSED, "连接未登记或已断开");
        }
        if (c.busy) {
            throw new ProtocolException(ProtocolException.Reason.BUSY, "同一连接仅允许一个未完成请求");
        }
        byte[] payload;
        try {
            payload = c.assembler.accept(frame, time.now());
        } catch (ProtocolException e) {
            c.resultFrame = GattProtocol.encodeResultFrame(c.requestSeq, GattProtocol.STATE_FINAL,
                    GattProtocol.RESULT_BAD_REQUEST, GattProtocol.STATUS_NONE);
            throw e;
        }
        if (payload == null) {
            return;
        }
        c.busy = true;
        c.requestSeq = c.requestSeq == 255 ? 1 : c.requestSeq + 1;
        final int seq = c.requestSeq;
        c.resultFrame = GattProtocol.encodeResultFrame(seq, GattProtocol.STATE_PENDING,
                GattProtocol.RESULT_NONE, GattProtocol.STATUS_NONE);
        final String id = connectionId;
        final byte[] body = payload;
        try {
            executor.execute(() -> process(id, seq, body));
        } catch (RejectedExecutionException e) {
            c.resultFrame = GattProtocol.encodeResultFrame(seq, GattProtocol.STATE_FINAL,
                    GattProtocol.RESULT_DB_ERROR, GattProtocol.STATUS_NONE);
            c.busy = false;
        }
    }

    private void process(String connectionId, int seq, byte[] payload) {
        BleCheckInProcessor.Outcome outcome;
        try {
            outcome = processor.process(payload, connectionId);
        } catch (RuntimeException e) {
            outcome = null;
        }
        synchronized (this) {
            Context c = contexts.get(connectionId);
            if (c == null) {
                return;
            }
            if (outcome == null) {
                c.resultFrame = GattProtocol.encodeResultFrame(seq, GattProtocol.STATE_FINAL,
                        GattProtocol.RESULT_DB_ERROR, GattProtocol.STATUS_NONE);
            } else {
                c.resultFrame = GattProtocol.encodeResultFrame(seq, GattProtocol.STATE_FINAL,
                        outcome.resultCode, outcome.status);
            }
            c.busy = false;
        }
    }
}
