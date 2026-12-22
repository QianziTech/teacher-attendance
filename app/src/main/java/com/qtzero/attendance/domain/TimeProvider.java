package com.qtzero.attendance.domain;

public interface TimeProvider {
    long now();

    TimeProvider SYSTEM = System::currentTimeMillis;
}