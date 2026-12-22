package com.qtzero.attendance.domain;

public enum SessionStatus {
    ONGOING("ongoing", "进行中"),
    ENDED("ended", "已结束");

    public final String code;
    public final String label;

    SessionStatus(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public static SessionStatus fromCode(String code) {
        if ("ended".equals(code)) {
            return ENDED;
        }
        return ONGOING;
    }
}