package com.qtzero.attendance.domain;

public final class FakeTime implements TimeProvider {
    private long now;

    public FakeTime(long start) {
        this.now = start;
    }

    @Override
    public long now() {
        return now;
    }

    public void set(long value) {
        this.now = value;
    }

    public void advance(long delta) {
        this.now += delta;
    }
}