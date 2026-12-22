package com.qtzero.attendance.web;

import com.qtzero.attendance.domain.TimeProvider;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

public final class RateLimiter {
    private final int maxRequests;
    private final long windowMs;
    private final TimeProvider time;
    private final Map<String, Deque<Long>> windows = new HashMap<>();

    public RateLimiter(int maxRequests, long windowMs, TimeProvider time) {
        if (maxRequests <= 0) {
            throw new IllegalArgumentException("maxRequests must be positive");
        }
        if (windowMs <= 0L) {
            throw new IllegalArgumentException("windowMs must be positive");
        }
        this.maxRequests = maxRequests;
        this.windowMs = windowMs;
        this.time = time;
    }

    public synchronized boolean allow(String key) {
        long now = time.now();
        long cutoff = now - windowMs;
        Deque<Long> stamps = windows.get(key);
        if (stamps == null) {
            stamps = new ArrayDeque<>();
            windows.put(key, stamps);
        }
        while (!stamps.isEmpty() && stamps.peekFirst() <= cutoff) {
            stamps.pollFirst();
        }
        if (stamps.size() >= maxRequests) {
            return false;
        }
        stamps.addLast(now);
        return true;
    }

    public synchronized void clear() {
        windows.clear();
    }
}