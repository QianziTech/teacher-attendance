package com.qtzero.attendance.ble;

import com.qtzero.attendance.ble.GattProtocol.ProtocolException;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class FrameAssemblerTest {
    private static final long T0 = 1_000_000L;
    private static final long TIMEOUT_MS = 10_000L;

    private static byte[] payload(int size) {
        byte[] out = new byte[size];
        for (int i = 0; i < size; i++) {
            out[i] = (byte) ((i * 7) & 0xFF);
        }
        return out;
    }

    private static byte[] acceptAll(FrameAssembler assembler, byte[] source, long start)
            throws ProtocolException {
        byte[] out = null;
        for (byte[] frame : GattProtocol.split(source)) {
            byte[] result = assembler.accept(frame, start);
            if (result != null) {
                out = result;
            }
        }
        return out;
    }

    @Test
    public void reassemblesSequentialFrames() throws Exception {
        FrameAssembler assembler = new FrameAssembler(TIMEOUT_MS);
        byte[] source = payload(40);
        List<byte[]> frames = GattProtocol.split(source);

        assertNull(assembler.accept(frames.get(0), T0));
        assertTrue(assembler.isInProgress());
        assertNull(assembler.accept(frames.get(1), T0 + 100L));
        byte[] out = assembler.accept(frames.get(2), T0 + 200L);

        assertArrayEquals(source, out);
        assertFalse(assembler.isInProgress());
    }

    @Test
    public void singleFrameAndMaxPayloadRequests() throws Exception {
        FrameAssembler assembler = new FrameAssembler(TIMEOUT_MS);
        assertArrayEquals(payload(1), acceptAll(assembler, payload(1), T0));
        assertArrayEquals(payload(GattProtocol.MAX_TOTAL_PAYLOAD),
                acceptAll(assembler, payload(GattProtocol.MAX_TOTAL_PAYLOAD), T0 + 1_000L));
        assertFalse(assembler.isInProgress());
    }

    @Test
    public void rejectsOutOfOrderFrameAndResets() throws Exception {
        FrameAssembler assembler = new FrameAssembler(TIMEOUT_MS);
        byte[] source = payload(40);
        List<byte[]> frames = GattProtocol.split(source);

        assembler.accept(frames.get(0), T0);
        try {
            assembler.accept(frames.get(2), T0 + 10L);
            fail("乱序分片应当被拒绝");
        } catch (ProtocolException e) {
            assertEquals(ProtocolException.Reason.OUT_OF_ORDER, e.reason);
        }
        assertFalse(assembler.isInProgress());

        // 复位后必须从 seq=0 重新开始，孤立的中段帧同样被拒绝
        try {
            assembler.accept(frames.get(1), T0 + 20L);
            fail("非首帧序号应当被拒绝");
        } catch (ProtocolException e) {
            assertEquals(ProtocolException.Reason.OUT_OF_ORDER, e.reason);
        }

        assertArrayEquals(source, acceptAll(assembler, source, T0 + 30L));
    }

    @Test
    public void rejectsTotalMismatch() throws Exception {
        FrameAssembler assembler = new FrameAssembler(TIMEOUT_MS);
        byte[] source = payload(40);
        List<byte[]> frames = GattProtocol.split(source);

        assembler.accept(frames.get(0), T0);
        byte[] differentTotal = frames.get(1).clone();
        differentTotal[2] = (byte) (frames.get(1)[2] + 1);
        try {
            assembler.accept(differentTotal, T0 + 10L);
            fail("总帧数不一致应当被拒绝");
        } catch (ProtocolException e) {
            assertEquals(ProtocolException.Reason.OUT_OF_ORDER, e.reason);
        }
        assertFalse(assembler.isInProgress());
    }

    @Test
    public void rejectsTimeoutAndResets() throws Exception {
        FrameAssembler assembler = new FrameAssembler(TIMEOUT_MS);
        List<byte[]> frames = GattProtocol.split(payload(40));

        assembler.accept(frames.get(0), T0);
        try {
            assembler.accept(frames.get(1), T0 + TIMEOUT_MS + 1L);
            fail("超时未完成的请求应当被拒绝");
        } catch (ProtocolException e) {
            assertEquals(ProtocolException.Reason.TIMEOUT, e.reason);
        }
        assertFalse(assembler.isInProgress());
    }

    @Test
    public void rejectsMalformedFrameAndResets() throws Exception {
        FrameAssembler assembler = new FrameAssembler(TIMEOUT_MS);
        List<byte[]> frames = GattProtocol.split(payload(40));

        assembler.accept(frames.get(0), T0);
        try {
            assembler.accept(new byte[]{1, 0}, T0 + 1L);
            fail("长度不足的帧应当被拒绝");
        } catch (ProtocolException e) {
            assertEquals(ProtocolException.Reason.TOO_SHORT, e.reason);
        }
        assertFalse(assembler.isInProgress());
    }
}
