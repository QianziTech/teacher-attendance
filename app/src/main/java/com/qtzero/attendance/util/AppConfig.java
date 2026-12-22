package com.qtzero.attendance.util;

public final class AppConfig {
    private AppConfig() {
    }

    public static final String PREFS = "attendance_prefs";
    public static final String KEY_HTTP_PORT = "http_port";
    public static final String KEY_BLE_TIMEOUT = "ble_timeout_sec";
    public static final String KEY_CURRENT_COURSE = "current_course_id";

    public static final int DEFAULT_HTTP_PORT = 8080;
    public static final int MIN_HTTP_PORT = 1024;
    public static final int MAX_HTTP_PORT = 65535;

    public static final int DEFAULT_BLE_TIMEOUT_SEC = 20;
    public static final int MIN_BLE_TIMEOUT_SEC = 5;
    public static final int MAX_BLE_TIMEOUT_SEC = 120;

    public static final String SERVICE_UUID = "7c5a3b20-6d8e-4f41-9b7a-2f6d1c8e5a01";
    public static final String CHARACTERISTIC_SESSION_UUID = "7c5a3b21-6d8e-4f41-9b7a-2f6d1c8e5a01";
    public static final String CHARACTERISTIC_CHECKIN_UUID = "7c5a3b22-6d8e-4f41-9b7a-2f6d1c8e5a01";
    public static final String CHARACTERISTIC_RESULT_UUID = "7c5a3b23-6d8e-4f41-9b7a-2f6d1c8e5a01";
}