package com.qtzero.attendance.domain;

public enum Source {
    NONE("none", "未签到"),
    BLE("ble", "BLE"),
    WEB("web", "Web"),
    MANUAL("manual", "人工"),
    DEMO("demo", "演示");

    public final String code;
    public final String label;

    Source(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public static Source fromCode(String code) {
        if (code == null) {
            return NONE;
        }
        for (Source s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        return NONE;
    }
}