package com.qtzero.attendance.ble;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.os.ParcelUuid;

import com.qtzero.attendance.util.AppConfig;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * BLE 广播：只携带项目专用 128 位 Service UUID，不带设备名、不带学号，也不修改系统蓝牙名称。
 */
final class BleAdvertiser {
    private static final long START_TIMEOUT_MS = 2000L;

    private final BluetoothAdapter adapter;
    private BluetoothLeAdvertiser advertiser;
    private AdvertiseCallback callback;
    private boolean advertising;
    private String lastError;

    BleAdvertiser(BluetoothAdapter adapter) {
        this.adapter = adapter;
    }

    /**
     * 启动广播并等待系统回调。返回 null 表示已确认启动成功；否则返回失败原因。
     * 超时未收到回调时按“已启动但未确认”处理，状态文本会提示教师复核。
     */
    synchronized String start() {
        BluetoothLeAdvertiser adv;
        try {
            adv = adapter.getBluetoothLeAdvertiser();
        } catch (SecurityException e) {
            return "缺少蓝牙广播权限，请先在「设置」页授予蓝牙权限";
        }
        if (adv == null) {
            return "当前设备或系统不支持 BLE 广播（外设模式），路线 A 不可用";
        }
        AdvertiseSettings settings = new AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
                .setConnectable(true)
                .setTimeout(0)
                .build();
        AdvertiseData data = new AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .setIncludeTxPowerLevel(false)
                .addServiceUuid(new ParcelUuid(UUID.fromString(AppConfig.SERVICE_UUID)))
                .build();
        final CountDownLatch latch = new CountDownLatch(1);
        final String[] failure = new String[1];
        AdvertiseCallback cb = new AdvertiseCallback() {
            @Override
            public void onStartSuccess(AdvertiseSettings settingsInEffect) {
                latch.countDown();
            }

            @Override
            public void onStartFailure(int errorCode) {
                failure[0] = describeFailure(errorCode);
                latch.countDown();
            }
        };
        try {
            adv.startAdvertising(settings, data, cb);
        } catch (SecurityException e) {
            return "缺少蓝牙广播权限，请先在「设置」页授予蓝牙权限";
        } catch (RuntimeException e) {
            return "启动蓝牙广播失败：" + safeMessage(e);
        }
        boolean confirmed;
        try {
            confirmed = latch.await(START_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            confirmed = false;
        }
        if (failure[0] != null) {
            lastError = failure[0];
            return failure[0];
        }
        this.advertiser = adv;
        this.callback = cb;
        this.advertising = true;
        this.lastError = confirmed ? null : "广播启动状态未确认，请确认学生能在浏览器中发现教师设备";
        return null;
    }

    synchronized void stop() {
        BluetoothLeAdvertiser adv = advertiser;
        AdvertiseCallback cb = callback;
        advertiser = null;
        callback = null;
        advertising = false;
        if (adv != null && cb != null) {
            try {
                adv.stopAdvertising(cb);
            } catch (RuntimeException ignored) {
                // 停止失败不影响令牌失效与 GATT 关闭
            }
        }
    }

    synchronized boolean isAdvertising() {
        return advertising;
    }

    synchronized String getLastError() {
        return lastError;
    }

    private static String describeFailure(int errorCode) {
        switch (errorCode) {
            case AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED:
                return "广播已在运行";
            case AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE:
                return "广播数据过大，无法启动";
            case AdvertiseCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS:
                return "系统广播资源不足，请稍后重试";
            case AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED:
                return "当前设备或系统不支持 BLE 广播（外设模式），路线 A 不可用";
            case AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR:
            default:
                return "蓝牙广播内部错误，请关闭后重试";
        }
    }

    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty() ? error.getClass().getSimpleName() : message;
    }
}
