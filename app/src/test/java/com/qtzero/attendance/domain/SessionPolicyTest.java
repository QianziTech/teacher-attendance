package com.qtzero.attendance.domain;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SessionPolicyTest {
    @Test
    public void lateAfter_acceptsBoundariesAndRejectsOutOfRange() {
        long start = 1_000_000L;
        assertEquals(start, SessionPolicy.lateAfter(start, 0));
        assertEquals(start + 240 * 60_000L, SessionPolicy.lateAfter(start, 240));
        try {
            SessionPolicy.lateAfter(start, -1);
            throw new AssertionError("应当拒绝负数分钟");
        } catch (IllegalArgumentException expected) {
        }
        try {
            SessionPolicy.lateAfter(start, 241);
            throw new AssertionError("应当拒绝超过 240 分钟");
        } catch (IllegalArgumentException expected) {
        }
    }

    @Test
    public void statusFor_boundaryIsPresent() {
        long lateAfter = 5_000L;
        assertEquals(Status.PRESENT, SessionPolicy.statusFor(5_000L, lateAfter));
        assertEquals(Status.PRESENT, SessionPolicy.statusFor(4_999L, lateAfter));
        assertEquals(Status.LATE, SessionPolicy.statusFor(5_001L, lateAfter));
    }

    @Test
    public void sessionStat_ratesAndEmptyStates() {
        SessionStat stat = new SessionStat(2, 1, 1, 2);
        assertEquals(6, stat.total);
        assertEquals(3, stat.actual);
        assertEquals(50.0, stat.rate(), 0.0001);
        assertEquals(60.0, stat.leaveExcludedRate(), 0.0001);
        assertEquals("50.0%", stat.rateText());
        assertEquals("60.0%", stat.leaveExcludedRateText());
        assertTrue(stat.summaryText().contains("应到 6"));
        assertTrue(stat.rateSummaryText().contains("扣除请假 60.0%"));

        SessionStat empty = new SessionStat(0, 0, 0, 0);
        assertFalse(empty.hasRate());
        assertEquals("—", empty.rateText());
        assertEquals("—", empty.leaveExcludedRateText());
        assertTrue(Double.isNaN(empty.rate()));

        SessionStat allLeave = new SessionStat(0, 0, 2, 0);
        assertTrue(allLeave.hasRate());
        assertEquals(0.0, allLeave.rate(), 0.0001);
        assertEquals("0.0%", allLeave.rateText());
        assertFalse(allLeave.hasLeaveExcludedRate());
        assertEquals("—", allLeave.leaveExcludedRateText());
        assertTrue(Double.isNaN(allLeave.leaveExcludedRate()));
    }

    @Test
    public void studentStat_rateFormatting() {
        StudentStat stat = new StudentStat(1L, "2023001", "张三", 3, 1, 1, 1, 0);
        assertEquals(2, stat.actual);
        assertEquals(66.6667, stat.rate(), 0.001);
        assertEquals("66.7%", stat.rateText());
        assertTrue(stat.summaryText().contains("场次 3"));

        StudentStat none = new StudentStat(2L, "2023002", "李四", 0, 0, 0, 0, 0);
        assertFalse(none.hasRate());
        assertEquals("—", none.rateText());
        assertTrue(Double.isNaN(none.rate()));
    }
}