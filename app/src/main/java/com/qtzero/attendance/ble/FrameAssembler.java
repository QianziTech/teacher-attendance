package com.qtzero.attendance.ble;

import com.qtzero.attendance.ble.GattProtocol.ProtocolException;

import java.util.Arrays;

/**
 * 单连接的分片重组器：按序接收帧、校验序号与总帧数、超时拒绝；出错即复位，避免半截请求污染后续帧。
 */
public final class FrameAssembler {
    private final long timeoutMs;

    private boolean inProgress;
    private byte[] buffer;
    private int received;
    private int expectedTotal;
    private int nextSeq;
    private long lastFrameAt;

    public FrameAssembler(long timeoutMs) {
        if (timeoutMs <= 0L) {
            throw new IllegalArgumentException("重组超时必须为正数");
        }
        this.timeoutMs = timeoutMs;
    }

    /**
     * 接收一帧；返回完整负载表示本次请求已收齐，返回 null 表示等待后续分片。
     * 任何协议错误都会先复位再抛出。
     */
    public synchronized byte[] accept(byte[] frameData, long now) throws ProtocolException {
        GattProtocol.Frame frame;
        try {
            frame = GattProtocol.parseFrame(frameData);
        } catch (ProtocolException e) {
            reset();
            throw e;
        }
        if (inProgress && now - lastFrameAt > timeoutMs) {
            reset();
            throw new ProtocolException(ProtocolException.Reason.TIMEOUT, "分片重组超时");
        }
        if (!inProgress) {
            if (frame.seq != 0) {
                throw new ProtocolException(ProtocolException.Reason.OUT_OF_ORDER, "首帧序号必须为 0");
            }
            // 非末帧固定 16 字节，因此首帧即可确定负载上限：(总帧数-1)*16 + 末帧长度 ≤ 256
            long maxPayload = (long) (frame.total - 1) * GattProtocol.MAX_FRAME_PAYLOAD
                    + GattProtocol.MAX_FRAME_PAYLOAD;
            if (maxPayload > GattProtocol.MAX_TOTAL_PAYLOAD) {
                throw new ProtocolException(ProtocolException.Reason.TOO_LARGE, "重组负载超过 256 字节");
            }
            buffer = new byte[GattProtocol.MAX_TOTAL_PAYLOAD];
            received = 0;
            expectedTotal = frame.total;
            nextSeq = 0;
            inProgress = true;
        } else {
            if (frame.total != expectedTotal || frame.seq != nextSeq) {
                reset();
                throw new ProtocolException(ProtocolException.Reason.OUT_OF_ORDER, "分片乱序或总帧数不一致");
            }
        }
        if (received + frame.len > GattProtocol.MAX_TOTAL_PAYLOAD) {
            reset();
            throw new ProtocolException(ProtocolException.Reason.TOO_LARGE, "重组负载超过 256 字节");
        }
        System.arraycopy(frame.payload, 0, buffer, received, frame.len);
        received += frame.len;
        nextSeq++;
        lastFrameAt = now;
        if (nextSeq == expectedTotal) {
            byte[] out = received == buffer.length ? buffer : Arrays.copyOf(buffer, received);
            reset();
            return out;
        }
        return null;
    }

    public synchronized void reset() {
        inProgress = false;
        buffer = null;
        received = 0;
        expectedTotal = 0;
        nextSeq = 0;
        lastFrameAt = 0L;
    }

    public synchronized boolean isInProgress() {
        return inProgress;
    }
}
