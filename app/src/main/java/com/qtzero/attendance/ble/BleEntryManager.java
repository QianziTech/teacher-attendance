package com.qtzero.attendance.ble;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;

import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.TimeProvider;
import com.qtzero.attendance.domain.TokenManager;
import com.qtzero.attendance.util.PermissionUtil;

import java.util.concurrent.Executor;

/**
 * 路线 A 蓝牙入口生命周期：校验能力与权限 → 生成 BLE 专用令牌 → 打开 GATT 服务 → 启动广播；
 * 停止时关闭广播与 GATT 并立即失效令牌。广播与连接状态由界面独立展示，连接成功不等于签到成功。
 */
public final class BleEntryManager {
    private final Context context;
    private final AttendanceService service;
    private final TimeProvider time;
    private final Executor executor;
    private final long assembleTimeoutMs;

    private BleAdvertiser advertiser;
    private GattAttendanceServer gattServer;
    private BleConnectionHub hub;
    private BleCheckInProcessor processor;
    private long sessionId = -1L;
    private boolean running;
    private boolean tokenEnabled;
    private String lastMessage = "未开启";

    public BleEntryManager(Context context, AttendanceService service, TimeProvider time,
                           Executor executor, long assembleTimeoutMs) {
        this.context = context.getApplicationContext();
        this.service = service;
        this.time = time;
        this.executor = executor;
        this.assembleTimeoutMs = assembleTimeoutMs;
    }

    public synchronized BleStartResult start(long sessionId) {
        if (running && this.sessionId == sessionId) {
            return new BleStartResult(true, "蓝牙签到已在运行");
        }
        if (running) {
            stopLocked();
        }
        BluetoothAdapter adapter = resolveAdapter();
        String reason = capabilityReason(adapter);
        if (reason != null) {
            lastMessage = reason;
            return BleStartResult.failure(reason);
        }
        try {
            service.enableBle(sessionId);
        } catch (RuntimeException e) {
            String message = e.getMessage() == null || e.getMessage().trim().isEmpty()
                    ? "无法开启蓝牙入口" : e.getMessage();
            lastMessage = message;
            return BleStartResult.failure(message);
        }
        BleCheckInProcessor createdProcessor = new BleCheckInProcessor(service, time);
        BleConnectionHub createdHub = new BleConnectionHub(createdProcessor, time, executor,
                () -> tokenBytes(sessionId), assembleTimeoutMs);
        GattAttendanceServer createdServer = new GattAttendanceServer(context, createdHub);
        String gattError = createdServer.open();
        if (gattError != null) {
            createdHub.shutdown();
            service.disableBle();
            lastMessage = gattError;
            return BleStartResult.failure(gattError);
        }
        BleAdvertiser createdAdvertiser = new BleAdvertiser(adapter);
        String advertiseError = createdAdvertiser.start();
        if (advertiseError != null) {
            createdServer.close();
            createdHub.shutdown();
            service.disableBle();
            lastMessage = advertiseError;
            return BleStartResult.failure(advertiseError);
        }
        this.processor = createdProcessor;
        this.hub = createdHub;
        this.gattServer = createdServer;
        this.advertiser = createdAdvertiser;
        this.sessionId = sessionId;
        this.running = true;
        this.tokenEnabled = true;
        this.lastMessage = "蓝牙签到已开启";
        return new BleStartResult(true, "蓝牙签到已开启");
    }

    public synchronized void stop() {
        stopLocked();
    }

    private void stopLocked() {
        BleAdvertiser currentAdvertiser = advertiser;
        GattAttendanceServer currentServer = gattServer;
        BleConnectionHub currentHub = hub;
        BleCheckInProcessor currentProcessor = processor;
        advertiser = null;
        gattServer = null;
        hub = null;
        processor = null;
        if (currentAdvertiser != null) {
            currentAdvertiser.stop();
        }
        if (currentServer != null) {
            currentServer.close();
        }
        if (currentHub != null) {
            currentHub.shutdown();
        }
        if (currentProcessor != null) {
            currentProcessor.clearLimits();
        }
        if (tokenEnabled) {
            try {
                service.disableBle();
            } catch (RuntimeException ignored) {
                // 令牌失效失败不影响本地资源释放
            }
        }
        tokenEnabled = false;
        running = false;
        sessionId = -1L;
        lastMessage = "已停止";
    }

    public synchronized boolean isRunning() {
        return running;
    }

    public synchronized long getSessionId() {
        return sessionId;
    }

    public synchronized int getConnectedCount() {
        return hub == null ? 0 : hub.connectionCount();
    }

    public synchronized String getStatusText() {
        if (!running || hub == null) {
            return lastMessage == null ? "未开启" : lastMessage;
        }
        StringBuilder sb = new StringBuilder("广播中");
        String warning = advertiser == null ? null : advertiser.getLastError();
        if (warning != null) {
            sb.append("（").append(warning).append("）");
        }
        sb.append(" · 已连接 ").append(hub.connectionCount()).append(" 台");
        int pending = hub.pendingCount();
        if (pending > 0) {
            sb.append(" · 处理中 ").append(pending).append(" 条");
        }
        return sb.toString();
    }

    private BluetoothAdapter resolveAdapter() {
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        return manager == null ? null : manager.getAdapter();
    }

    private String capabilityReason(BluetoothAdapter adapter) {
        if (!PermissionUtil.hasBlePermissions(context)) {
            return "缺少蓝牙权限，请先在「设置」页授予蓝牙权限";
        }
        if (adapter == null) {
            return "未检测到蓝牙硬件，路线 A 不可用，请使用路线 B 或人工点名";
        }
        try {
            if (!adapter.isEnabled()) {
                return "系统蓝牙未开启，请先打开蓝牙后重试";
            }
            if (!adapter.isMultipleAdvertisementSupported() || adapter.getBluetoothLeAdvertiser() == null) {
                return "当前设备或系统不支持 BLE 广播（外设模式），路线 A 不可用，请使用路线 B 或人工点名";
            }
        } catch (SecurityException e) {
            return "缺少蓝牙权限，请先在「设置」页授予蓝牙权限";
        }
        return null;
    }

    private byte[] tokenBytes(long sessionId) {
        TokenManager.RuntimeSnapshot snapshot = service.getRuntimeSnapshot(sessionId);
        if (snapshot == null || !snapshot.bleEnabled || snapshot.bleToken == null) {
            return null;
        }
        try {
            return GattProtocol.hexToBytes(snapshot.bleToken);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
