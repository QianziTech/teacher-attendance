package com.qtzero.attendance.domain;

public enum Status {
    PRESENT("present", "已到"),
    LATE("late", "迟到"),
    LEAVE("leave", "请假"),
    ABSENT("absent", "未到");

    public final String code;
    public final String label;

    Status(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public static Status fromCode(String code) {
        if (code == null) {
            return ABSENT;
        }
        for (Status s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        return ABSENT;
    }

    public boolean countsAsAttended() {
        return this == PRESENT || this == LATE;
    }
}