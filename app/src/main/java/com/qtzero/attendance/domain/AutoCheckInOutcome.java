package com.qtzero.attendance.domain;

public final class AutoCheckInOutcome {
    public final ResultCode code;
    public final Status status;

    public AutoCheckInOutcome(ResultCode code, Status status) {
        this.code = code;
        this.status = status;
    }

    public static AutoCheckInOutcome of(ResultCode code, Status status) {
        return new AutoCheckInOutcome(code, status);
    }

    public static AutoCheckInOutcome error(ResultCode code) {
        return new AutoCheckInOutcome(code, null);
    }
}