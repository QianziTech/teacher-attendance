package com.qtzero.attendance.domain;

public final class SessionPolicy {
    public static final long CODE_TTL_MS = 120_000L;
    public static final int MIN_LATE_MINUTES = 0;
    public static final int MAX_LATE_MINUTES = 240;

    private SessionPolicy() {
    }

    public static Status statusFor(long now, long lateAfter) {
        return now <= lateAfter ? Status.PRESENT : Status.LATE;
    }

    public static long lateAfter(long startTime, int lateMinutes) {
        if (lateMinutes < MIN_LATE_MINUTES || lateMinutes > MAX_LATE_MINUTES) {
            throw new IllegalArgumentException("迟到判定分钟数需在 0～240 之间");
        }
        return startTime + lateMinutes * 60_000L;
    }

    public static SessionStat buildStat(int present, int late, int leave, int absent) {
        return new SessionStat(present, late, leave, absent);
    }
}