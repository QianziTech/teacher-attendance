package com.qtzero.attendance.ble;

import com.qtzero.attendance.ble.GattProtocol.ProtocolException;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class GattProtocolTest {
    private static byte[] payload(int size) {
        byte[] out = new byte[size];
        for (int i = 0; i < size; i++) {
            out[i] = (byte) (i & 0xFF);
        }
        return out;
    }

    private static byte[] frame(int version, int seq, int total, int len, int payloadBytes) {
        byte[] out = new byte[GattProtocol.HEADER_SIZE + payloadBytes];
        out[0] = (byte) version;
        out[1] = (byte) seq;
        out[2] = (byte) total;
        out[3] = (byte) len;
        for (int i = 0; i < payloadBytes; i++) {
            out[GattProtocol.HEADER_SIZE + i] = (byte) (i + 1);
        }
        return out;
    }

    private static void assertReason(ProtocolException.Reason expected, byte[] data) {
        try {
            GattProtocol.parseFrame(data);
            fail("应当拒绝该帧");
        } catch (ProtocolException e) {
            assertEquals(expected, e.reason);
        }
    }

    @Test
    public void splitAndParseRoundTripForAllBoundarySizes() throws Exception {
        int[] sizes = {1, 15, 16, 17, 31, 32, 33, 255, 256};
        for (int size : sizes) {
            byte[] source = payload(size);
            List<byte[]> frames = GattProtocol.split(source);
            int expectedFrames = (size + GattProtocol.MAX_FRAME_PAYLOAD - 1) / GattProtocol.MAX_FRAME_PAYLOAD;
            assertEquals(expectedFrames, frames.size());

            byte[] rebuilt = new byte[size];
            int offset = 0;
            for (int i = 0; i < frames.size(); i++) {
                GattProtocol.Frame parsed = GattProtocol.parseFrame(frames.get(i));
                assertEquals(GattProtocol.VERSION, parsed.version);
                assertEquals(i, parsed.seq);
                assertEquals(expectedFrames, parsed.total);
                assertTrue(parsed.len >= 1 && parsed.len <= GattProtocol.MAX_FRAME_PAYLOAD);
                if (i < expectedFrames - 1) {
                    assertEquals(GattProtocol.MAX_FRAME_PAYLOAD, parsed.len);
                }
                System.arraycopy(parsed.payload, 0, rebuilt, offset, parsed.len);
                offset += parsed.len;
            }
            assertEquals(size, offset);
            assertArrayEquals(source, rebuilt);
        }
    }

    @Test
    public void splitRejectsEmptyAndOversizedPayload() {
        try {
            GattProtocol.split(new byte[0]);
            fail("空负载应当被拒绝");
        } catch (IllegalArgumentException expected) {
            // 预期
        }
        try {
            GattProtocol.split(new byte[GattProtocol.MAX_TOTAL_PAYLOAD + 1]);
            fail("超过 256 字节应当被拒绝");
        } catch (IllegalArgumentException expected) {
            // 预期
        }
    }

    @Test
    public void parseRejectsMalformedFrames() {
        assertReason(ProtocolException.Reason.TOO_SHORT, new byte[]{1, 0, 1});
        assertReason(ProtocolException.Reason.TOO_SHORT, null);
        assertReason(ProtocolException.Reason.BAD_VERSION, frame(2, 0, 1, 1, 1));
        assertReason(ProtocolException.Reason.BAD_TOTAL, frame(1, 0, 0, 1, 1));
        assertReason(ProtocolException.Reason.BAD_TOTAL, frame(1, 0, 17, 1, 1));
        assertReason(ProtocolException.Reason.OUT_OF_ORDER, frame(1, 1, 1, 1, 1));
        assertReason(ProtocolException.Reason.BAD_LENGTH, frame(1, 0, 1, 0, 0));
        assertReason(ProtocolException.Reason.BAD_LENGTH, frame(1, 0, 1, 17, 17));
        // 帧头声明长度与实际字节数不一致
        assertReason(ProtocolException.Reason.BAD_LENGTH, frame(1, 0, 1, 2, 1));
        // 非末帧负载必须为 16 字节
        assertReason(ProtocolException.Reason.BAD_LENGTH, frame(1, 0, 2, 4, 4));
    }

    @Test
    public void resultFrameRoundTripAndValidation() throws Exception {
        byte[] bytes = GattProtocol.encodeResultFrame(7, GattProtocol.STATE_FINAL,
                GattProtocol.RESULT_OK_LATE, GattProtocol.STATUS_LATE);
        assertEquals(GattProtocol.RESULT_FRAME_SIZE, bytes.length);
        assertEquals(0, bytes[5]);

        GattProtocol.ResultFrame decoded = GattProtocol.decodeResultFrame(bytes);
        assertEquals(GattProtocol.VERSION, decoded.version);
        assertEquals(7, decoded.requestSeq);
        assertEquals(GattProtocol.STATE_FINAL, decoded.state);
        assertEquals(GattProtocol.RESULT_OK_LATE, decoded.resultCode);
        assertEquals(GattProtocol.STATUS_LATE, decoded.status);

        // 请求序号按字节回绕
        GattProtocol.ResultFrame wrapped = GattProtocol.decodeResultFrame(
                GattProtocol.encodeResultFrame(257, GattProtocol.STATE_PENDING,
                        GattProtocol.RESULT_NONE, GattProtocol.STATUS_NONE));
        assertEquals(1, wrapped.requestSeq);

        GattProtocol.ResultFrame idle = GattProtocol.decodeResultFrame(GattProtocol.idleResultFrame());
        assertEquals(0, idle.requestSeq);
        assertEquals(GattProtocol.STATE_IDLE, idle.state);

        try {
            GattProtocol.decodeResultFrame(new byte[5]);
            fail("结果帧长度必须为 6 字节");
        } catch (ProtocolException e) {
            assertEquals(ProtocolException.Reason.BAD_LENGTH, e.reason);
        }
        byte[] badVersion = GattProtocol.idleResultFrame();
        badVersion[0] = 9;
        try {
            GattProtocol.decodeResultFrame(badVersion);
            fail("结果帧版本必须为 1");
        } catch (ProtocolException e) {
            assertEquals(ProtocolException.Reason.BAD_VERSION, e.reason);
        }
    }

    @Test
    public void hexTokenConversion() {
        byte[] bytes = GattProtocol.hexToBytes("000102030405060708090a0b0c0d0e0f");
        assertEquals(GattProtocol.SESSION_TOKEN_BYTES, bytes.length);
        assertEquals(0x00, bytes[0] & 0xFF);
        assertEquals(0x0F, bytes[15] & 0xFF);
        assertArrayEquals(bytes, GattProtocol.hexToBytes("000102030405060708090A0B0C0D0E0F"));

        try {
            GattProtocol.hexToBytes("abc");
            fail("长度不足应当被拒绝");
        } catch (IllegalArgumentException expected) {
            // 预期
        }
        try {
            GattProtocol.hexToBytes("zz0102030405060708090a0b0c0d0e0f");
            fail("非十六进制字符应当被拒绝");
        } catch (IllegalArgumentException expected) {
            // 预期
        }
    }
}
