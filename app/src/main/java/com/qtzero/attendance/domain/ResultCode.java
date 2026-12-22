package com.qtzero.attendance.domain;

public enum ResultCode {
    OK_PRESENT,
    OK_LATE,
    ALREADY_CHECKED_IN,
    NEEDS_TEACHER,
    INVALID_TOKEN,
    ENTRY_CLOSED,
    SESSION_CLOSED,
    INVALID_CODE,
    NOT_IN_ROSTER,
    RATE_LIMITED,
    BAD_REQUEST,
    DB_ERROR;

    public boolean isSuccess() {
        return this == OK_PRESENT || this == OK_LATE || this == ALREADY_CHECKED_IN;
    }

    public boolean isFirstSuccess() {
        return this == OK_PRESENT || this == OK_LATE;
    }
}