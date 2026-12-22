package com.qtzero.attendance.domain;

import org.junit.Test;

import java.security.SecureRandom;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TokenManagerTest {
    private static final long SESSION = 7L;
    private static final long T0 = 1_700_000_000_000L;

    private static SecureRandom deterministic() {
        return new SecureRandom() {
            private int n = 0;
            private int fill = 0xAA;

            @Override
            public int nextInt(int bound) {
                return (n++ * 111111) % bound;
            }

            @Override
            public void nextBytes(byte[] bytes) {
                fill++;
                Arrays.fill(bytes, (byte) fill);
            }
        };
    }

    @Test
    public void attachSession_generatesSixDigitCodeWithTtl() {
        TokenManager tokens = new TokenManager(deterministic());
        tokens.attachSession(SESSION, T0);
        TokenManager.RuntimeSnapshot snap = tokens.snapshot(SESSION, T0);
        assertEquals("000000", snap.code);
        assertEquals(T0 + SessionPolicy.CODE_TTL_MS, snap.codeExpiresAt);
        assertEquals(SessionPolicy.CODE_TTL_MS, snap.remainingMs(T0));
        assertEquals(0L, snap.remainingMs(T0 + SessionPolicy.CODE_TTL_MS + 1));
        assertFalse(snap.codeExpired(T0 + 119_999L));
        assertTrue(snap.codeExpired(T0 + 120_000L));
        assertTrue(tokens.validateCode("000000", T0));
        assertFalse(tokens.validateCode("000000", T0 + 120_000L));
        assertFalse(tokens.validateCode("000001", T0));
        assertTrue(snap.webToken == null && !snap.webEnabled);
    }

    @Test
    public void enableWeb_tokenIs32HexAndIdempotentUntilDisabled() {
        TokenManager tokens = new TokenManager(deterministic());
        tokens.attachSession(SESSION, T0);
        String web = tokens.enableWeb(SESSION, T0);
        assertTrue(AttendanceService.isValidHexToken(web));
        assertEquals("abababababababababababababababab", web);
        assertEquals(web, tokens.enableWeb(SESSION, T0 + 5));
        assertEquals(SESSION, tokens.sessionIdForWebToken(web));
        assertEquals(-1L, tokens.sessionIdForBleToken(web));
        assertEquals(-1L, tokens.sessionIdForWebToken(web.toUpperCase()));
        assertEquals(-1L, tokens.sessionIdForWebToken("not-a-token"));
        assertTrue(tokens.snapshot(SESSION, T0).webEnabled);

        tokens.disableWeb();
        assertEquals(-1L, tokens.sessionIdForWebToken(web));
        TokenManager.RuntimeSnapshot snap = tokens.snapshot(SESSION, T0);
        assertFalse(snap.webEnabled);
        assertNull(snap.webToken);
        String again = tokens.enableWeb(SESSION, T0 + 10);
        assertTrue(AttendanceService.isValidHexToken(again));
        assertEquals(SESSION, tokens.sessionIdForWebToken(again));
        assertEquals(-1L, tokens.sessionIdForWebToken(web));
    }

    @Test
    public void webAndBleTokensAreIndependent() {
        TokenManager tokens = new TokenManager(deterministic());
        tokens.attachSession(SESSION, T0);
        String web = tokens.enableWeb(SESSION, T0);
        String ble = tokens.enableBle(SESSION, T0);
        assertTrue(AttendanceService.isValidHexToken(ble));
        assertEquals(SESSION, tokens.sessionIdForWebToken(web));
        assertEquals(SESSION, tokens.sessionIdForBleToken(ble));
        assertNotEquals(web, ble);
        assertEquals(-1L, tokens.sessionIdForBleToken(web));
        assertEquals(-1L, tokens.sessionIdForWebToken(ble));
        // 关闭 Web 不影响 BLE。
        tokens.disableWeb();
        assertEquals(SESSION, tokens.sessionIdForBleToken(ble));
    }

    @Test
    public void refreshCode_rotatesAndExtendsTtl() {
        TokenManager tokens = new TokenManager(deterministic());
        tokens.attachSession(SESSION, T0);
        String first = tokens.snapshot(SESSION, T0).code;
        String second = tokens.refreshCode(SESSION, T0 + 60_000L);
        assertNotEquals(first, second);
        assertEquals("6 digits", 6, second.length());
        assertTrue(AttendanceService.isDigits(second));
        assertEquals(T0 + 60_000L + SessionPolicy.CODE_TTL_MS,
                tokens.snapshot(SESSION, T0 + 60_000L).codeExpiresAt);

        // 验证码过期后刷新，旧码仍不可用
        long later = T0 + 60_000L + SessionPolicy.CODE_TTL_MS;
        assertFalse(tokens.validateCode(second, later));
        String third = tokens.refreshCode(SESSION, later);
        assertTrue(tokens.validateCode(third, later));
    }

    @Test
    public void attachingAnotherSessionClearsRuntimeState() {
        TokenManager tokens = new TokenManager(deterministic());
        tokens.attachSession(SESSION, T0);
        String web = tokens.enableWeb(SESSION, T0);
        String ble = tokens.enableBle(SESSION, T0);
        assertNotEquals(0L, tokens.getAttachedSessionId());

        tokens.attachSession(8L, T0 + 1);
        assertEquals(8L, tokens.getAttachedSessionId());
        assertEquals(-1L, tokens.sessionIdForWebToken(web));
        assertEquals(-1L, tokens.sessionIdForBleToken(ble));
        assertEquals(-1L, tokens.sessionIdForWebToken(tokens.snapshot(8L, T0).webToken));

        String web2 = tokens.enableWeb(8L, T0 + 2);
        tokens.detachSession(SESSION);
        assertEquals(8L, tokens.getAttachedSessionId());
        assertEquals(8L, tokens.sessionIdForWebToken(web2));
        tokens.detachSession(8L);
        assertEquals(-1L, tokens.sessionIdForWebToken(web2));
        assertEquals(-1L, tokens.getAttachedSessionId());
        assertFalse(tokens.snapshot(SESSION, T0).webEnabled);
    }

    @Test
    public void toHex_andStopAll() {
        assertEquals("00ff7a", TokenManager.toHex(new byte[]{0x00, (byte) 0xFF, 0x7A}));
        TokenManager tokens = new TokenManager(deterministic());
        tokens.attachSession(SESSION, T0);
        String web = tokens.enableWeb(SESSION, T0);
        tokens.stopAll();
        assertEquals(-1L, tokens.sessionIdForWebToken(web));
        assertEquals(-1L, tokens.getAttachedSessionId());
        assertNull(tokens.snapshot(SESSION, T0).code);
    }
}