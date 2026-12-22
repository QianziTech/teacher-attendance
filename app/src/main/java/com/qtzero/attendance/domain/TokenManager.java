package com.qtzero.attendance.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;

/**
 * 场次运行时令牌与签到码。所有状态只保存在内存，不写数据库、不写日志。
 */
public final class TokenManager {
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    public static final class RuntimeSnapshot {
        public final long sessionId;
        public final boolean webEnabled;
        public final boolean bleEnabled;
        public final String webToken;
        public final String bleToken;
        public final String code;
        public final long codeExpiresAt;

        RuntimeSnapshot(long sessionId, boolean webEnabled, boolean bleEnabled,
                        String webToken, String bleToken, String code, long codeExpiresAt) {
            this.sessionId = sessionId;
            this.webEnabled = webEnabled;
            this.bleEnabled = bleEnabled;
            this.webToken = webToken;
            this.bleToken = bleToken;
            this.code = code;
            this.codeExpiresAt = codeExpiresAt;
        }

        public boolean codeExpired(long now) {
            return codeExpiresAt <= now;
        }

        public long remainingMs(long now) {
            return Math.max(0L, codeExpiresAt - now);
        }
    }

    private final SecureRandom random;
    private long sessionId = -1L;
    private boolean webEnabled;
    private boolean bleEnabled;
    private String webToken;
    private String bleToken;
    private String code;
    private long codeExpiresAt;

    public TokenManager() {
        this(new SecureRandom());
    }

    public TokenManager(SecureRandom random) {
        this.random = random;
    }

    public synchronized void attachSession(long sessionId, long now) {
        if (sessionId <= 0) {
            throw new IllegalArgumentException("无效场次");
        }
        if (this.sessionId == sessionId) {
            if (code == null) {
                rotateCodeLocked(now);
            }
            return;
        }
        clearLocked();
        this.sessionId = sessionId;
        rotateCodeLocked(now);
    }

    public synchronized long getAttachedSessionId() {
        return sessionId;
    }

    public synchronized String enableWeb(long sessionId, long now) {
        ensureAttachedLocked(sessionId, now);
        if (!webEnabled || webToken == null) {
            webToken = newTokenLocked();
            webEnabled = true;
        }
        return webToken;
    }

    public synchronized void disableWeb() {
        webEnabled = false;
        webToken = null;
    }

    public synchronized String enableBle(long sessionId, long now) {
        ensureAttachedLocked(sessionId, now);
        if (!bleEnabled || bleToken == null) {
            bleToken = newTokenLocked();
            bleEnabled = true;
        }
        return bleToken;
    }

    public synchronized void disableBle() {
        bleEnabled = false;
        bleToken = null;
    }

    public synchronized String refreshCode(long sessionId, long now) {
        ensureAttachedLocked(sessionId, now);
        rotateCodeLocked(now);
        return code;
    }

    public synchronized RuntimeSnapshot snapshot(long sessionId, long now) {
        if (this.sessionId != sessionId) {
            return new RuntimeSnapshot(sessionId, false, false, null, null, null, 0L);
        }
        return new RuntimeSnapshot(sessionId, webEnabled, bleEnabled, webToken, bleToken, code, codeExpiresAt);
    }

    public synchronized long sessionIdForWebToken(String token) {
        if (!webEnabled || token == null || webToken == null || !constantTimeEquals(webToken, token)) {
            return -1L;
        }
        return sessionId;
    }

    public synchronized long sessionIdForBleToken(String token) {
        if (!bleEnabled || token == null || bleToken == null || !constantTimeEquals(bleToken, token)) {
            return -1L;
        }
        return sessionId;
    }

    public synchronized boolean validateCode(String input, long now) {
        if (code == null || input == null || codeExpiresAt <= now) {
            return false;
        }
        return constantTimeEquals(code, input);
    }

    public synchronized void detachSession(long sessionId) {
        if (this.sessionId == sessionId) {
            clearLocked();
        }
    }

    public synchronized void stopAll() {
        clearLocked();
    }

    private void ensureAttachedLocked(long sessionId, long now) {
        if (this.sessionId != sessionId) {
            attachSession(sessionId, now);
        } else if (code == null) {
            rotateCodeLocked(now);
        }
    }

    private void clearLocked() {
        sessionId = -1L;
        webEnabled = false;
        bleEnabled = false;
        webToken = null;
        bleToken = null;
        code = null;
        codeExpiresAt = 0L;
    }

    private void rotateCodeLocked(long now) {
        int value = random.nextInt(1_000_000);
        code = String.format(Locale.US, "%06d", value);
        codeExpiresAt = now + SessionPolicy.CODE_TTL_MS;
    }

    private String newTokenLocked() {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        return toHex(bytes);
    }

    public static String toHex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = HEX[v >>> 4];
            out[i * 2 + 1] = HEX[v & 0x0F];
        }
        return new String(out);
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}