package com.qtzero.attendance.util;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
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

    /** 系统蓝牙是否已开启；无法判断（无硬件或权限不足）时返回 null。 */
    public static Boolean bluetoothEnabled(Context context) {
        BluetoothAdapter adapter = adapter(context);
        if (adapter == null) {
            return null;
        }
        try {
            return adapter.isEnabled();
        } catch (SecurityException e) {
            return null;
        }
    }

    /** 是否支持 BLE 广播（外设模式）；无法判断时返回 null。 */
    public static Boolean advertisingSupported(Context context) {
        BluetoothAdapter adapter = adapter(context);
        if (adapter == null) {
            return null;
        }
        try {
            return adapter.isMultipleAdvertisementSupported() && adapter.getBluetoothLeAdvertiser() != null;
        } catch (SecurityException e) {
            return null;
        }
    }

    public static String statusText(Context context) {
        StringBuilder sb = new StringBuilder();
        sb.append(hasBlePermissions(context) ? "蓝牙权限：已授予" : "蓝牙权限：未授予");
        if (!hasBleHardware(context)) {
            sb.append(" · 未检测到 BLE 硬件，路线 A 不可用");
            return sb.toString();
        }
        sb.append(" · 支持 BLE 硬件");
        Boolean enabled = bluetoothEnabled(context);
        sb.append(enabled == null ? " · 蓝牙开关：未知" : enabled ? " · 蓝牙已开启" : " · 蓝牙未开启");
        Boolean advertising = advertisingSupported(context);
        sb.append(advertising == null
                ? " · 广播能力：未知"
                : advertising ? " · 支持 BLE 广播（外设模式）" : " · 不支持 BLE 广播（外设模式）");
        return sb.toString();
    }

    public static void requestBlePermissions(Activity activity, int requestCode) {
        String[] permissions = requiredBlePermissions();
        if (permissions.length == 0) {
            return;
        }
        ActivityCompat.requestPermissions(activity, permissions, requestCode);
    }

    private static BluetoothAdapter adapter(Context context) {
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        return manager == null ? null : manager.getAdapter();
    }
}
