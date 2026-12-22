package com.qtzero.attendance.domain;

public enum SessionMode {
    BLE("ble", "仅 BLE"),
    WEB("web", "仅局域网 Web"),
    BOTH("both", "双入口（BLE + Web）"),
    MANUAL("manual", "仅人工点名");

    public final String code;
    public final String label;

    SessionMode(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public boolean allowsWeb() {
        return this == WEB || this == BOTH;
    }

    public boolean allowsBle() {
        return this == BLE || this == BOTH;
    }

    public static SessionMode fromCode(String code) {
        if (code != null) {
            for (SessionMode m : values()) {
                if (m.code.equals(code)) {
                    return m;
                }
            }
        }
        return MANUAL;
    }

    public static SessionMode fromLabel(String label) {
        if (label != null) {
            for (SessionMode m : values()) {
                if (m.label.equals(label)) {
                    return m;
                }
            }
        }
        return MANUAL;
    }
}