package com.qtzero.attendance.ble;

/** 路线 A 蓝牙入口的启动结果。 */
public final class BleStartResult {
    public final boolean success;
    public final String message;

    public BleStartResult(boolean success, String message) {
        this.success = success;
        this.message = message;
    }

    public static BleStartResult failure(String message) {
        return new BleStartResult(false, message);
    }
}
