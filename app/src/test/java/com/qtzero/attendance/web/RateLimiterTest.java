package com.qtzero.attendance.web;

import com.qtzero.attendance.domain.FakeTime;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RateLimiterTest {
    @Test
    public void allowsUpToLimitWithinWindowThenBlocks() {
        FakeTime time = new FakeTime(1_000_000L);
        RateLimiter limiter = new RateLimiter(3, 60_000L, time);
        assertTrue(limiter.allow("ip:1"));
        assertTrue(limiter.allow("ip:1"));
        assertTrue(limiter.allow("ip:1"));
        assertFalse(limiter.allow("ip:1"));
        assertTrue(limiter.allow("ip:2"));
        assertTrue(limiter.allow("ip:1:2023001"));
    }

    @Test
    public void windowSlidesAtBoundary() {
        FakeTime time = new FakeTime(1_000_000L);
        RateLimiter limiter = new RateLimiter(2, 60_000L, time);
        assertTrue(limiter.allow("k"));
        time.advance(30_000L);
        assertTrue(limiter.allow("k"));
        assertFalse(limiter.allow("k"));
        // 第一个时间戳 == cutoff 时被淘汰
        time.advance(30_000L);
        assertTrue(limiter.allow("k"));
        assertFalse(limiter.allow("k"));
        time.advance(30_000L);
        // 第二个旧时间戳（1_030_000）过期，空出一个名额；1_060_000 仍在窗口内
        assertTrue(limiter.allow("k"));
        assertFalse(limiter.allow("k"));
        time.advance(30_000L);
        assertTrue(limiter.allow("k"));
    }

    @Test
    public void clearResetsAllWindows() {
        FakeTime time = new FakeTime(5L);
        RateLimiter limiter = new RateLimiter(1, 10_000L, time);
        assertTrue(limiter.allow("a"));
        assertFalse(limiter.allow("a"));
        limiter.clear();
        assertTrue(limiter.allow("a"));
    }

    @Test
    public void rejectsInvalidConstructorArguments() {
        FakeTime time = new FakeTime(0L);
        boolean threw = false;
        try {
            new RateLimiter(0, 1000L, time);
        } catch (IllegalArgumentException expected) {
            threw = true;
        }
        assertTrue(threw);
        threw = false;
        try {
            new RateLimiter(1, 0L, time);
        } catch (IllegalArgumentException expected) {
            threw = true;
        }
        assertTrue(threw);
    }
}