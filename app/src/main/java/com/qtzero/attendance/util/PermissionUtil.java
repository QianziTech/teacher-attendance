package com.qtzero.attendance.util;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

public final class PermissionUtil {
    private PermissionUtil() {
    }

    public static String[] requiredBlePermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            return new String[]{
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT
            };
        }
        return new String[0];
    }

    public static boolean hasBlePermissions(Context context) {
        if (Build.VERSION.SDK_INT < 31) {
            return true;
        }
        for (String permission : requiredBlePermissions()) {
            if (ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    public static boolean hasBleHardware(Context context) {
        return context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE);
    }

    public static String statusText(Context context) {
        StringBuilder sb = new StringBuilder();
        sb.append(hasBlePermissions(context) ? "蓝牙权限：已授予" : "蓝牙权限：未授予");
        sb.append(hasBleHardware(context) ? " · 支持 BLE 硬件" : " · 未检测到 BLE 硬件");
        sb.append("（路线 A 实现后启用）");
        return sb.toString();
    }

    public static void requestBlePermissions(Activity activity, int requestCode) {
        String[] permissions = requiredBlePermissions();
        if (permissions.length == 0) {
            return;
        }
        ActivityCompat.requestPermissions(activity, permissions, requestCode);
    }
}