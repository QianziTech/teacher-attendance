package com.qtzero.attendance.ble;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;

import com.qtzero.attendance.ble.GattProtocol.ProtocolException;
import com.qtzero.attendance.util.AppConfig;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * 教师端 GATT 服务：SESSION(Read) / CHECKIN(Write) / RESULT(Read)。
 *
 * <p>本类只做协议转发与 GATT 应答，业务结果由 {@link BleConnectionHub} 在数据库提交后写入结果帧；
 * 写入应答成功只代表通讯层 ACK，不等于签到成功。
 */
final class GattAttendanceServer {
    private static final UUID SERVICE = UUID.fromString(AppConfig.SERVICE_UUID);
    private static final UUID SESSION = UUID.fromString(AppConfig.CHARACTERISTIC_SESSION_UUID);
    private static final UUID CHECKIN = UUID.fromString(AppConfig.CHARACTERISTIC_CHECKIN_UUID);
    private static final UUID RESULT = UUID.fromString(AppConfig.CHARACTERISTIC_RESULT_UUID);

    private final Context context;
    private final BleConnectionHub hub;
    private final Set<BluetoothDevice> devices = new HashSet<>();
    private BluetoothGattServer server;

    GattAttendanceServer(Context context, BleConnectionHub hub) {
        this.context = context.getApplicationContext();
        this.hub = hub;
    }

    /** 打开 GATT 服务并注册特征；返回 null 表示成功，否则返回失败原因。 */
    synchronized String open() {
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        if (manager == null) {
            return "系统不支持蓝牙，路线 A 不可用";
        }
        BluetoothGattServer opened;
        try {
            opened = manager.openGattServer(context, callback);
        } catch (SecurityException e) {
            return "缺少蓝牙连接权限，请先在「设置」页授予蓝牙权限";
        } catch (RuntimeException e) {
            return "打开 GATT 服务失败：" + safeMessage(e);
        }
        if (opened == null) {
            return "无法打开 GATT 服务，路线 A 不可用";
        }
        BluetoothGattService service = new BluetoothGattService(SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY);
        service.addCharacteristic(new BluetoothGattCharacteristic(SESSION,
                BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ));
        service.addCharacteristic(new BluetoothGattCharacteristic(CHECKIN,
                BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE));
        service.addCharacteristic(new BluetoothGattCharacteristic(RESULT,
                BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ));
        boolean added;
        try {
            added = opened.addService(service);
        } catch (SecurityException e) {
            closeQuietly(opened);
            return "缺少蓝牙连接权限，请先在「设置」页授予蓝牙权限";
        } catch (RuntimeException e) {
            closeQuietly(opened);
            return "注册 GATT 服务失败：" + safeMessage(e);
        }
        if (!added) {
            closeQuietly(opened);
            return "注册 GATT 服务失败，请关闭后重试";
        }
        this.server = opened;
        return null;
    }

    synchronized void close() {
        BluetoothGattServer current = server;
        server = null;
        if (current == null) {
            devices.clear();
            return;
        }
        for (BluetoothDevice device : devices) {
            try {
                current.cancelConnection(device);
            } catch (RuntimeException ignored) {
                // 连接取消失败不影响服务关闭
            }
        }
        devices.clear();
        try {
            current.clearServices();
        } catch (RuntimeException ignored) {
            // 部分系统在 close 前 clearServices 会抛异常，可忽略
        }
        closeQuietly(current);
    }

    synchronized boolean isOpen() {
        return server != null;
    }

    private final BluetoothGattServerCallback callback = new BluetoothGattServerCallback() {
        @Override
        public void onConnectionStateChange(BluetoothDevice device, int status, int newState) {
            String id = addressOf(device);
            if (id == null) {
                return;
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                synchronized (GattAttendanceServer.this) {
                    devices.add(device);
                }
                hub.open(id);
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                synchronized (GattAttendanceServer.this) {
                    devices.remove(device);
                }
                hub.close(id);
            }
        }

        @Override
        public void onCharacteristicReadRequest(BluetoothDevice device, int requestId, int offset,
                                                BluetoothGattCharacteristic characteristic) {
            BluetoothGattServer current = server;
            if (current == null) {
                return;
            }
            if (offset != 0) {
                respond(current, device, requestId, BluetoothGatt.GATT_INVALID_OFFSET, null);
                return;
            }
            UUID uuid = characteristic.getUuid();
            byte[] value;
            if (SESSION.equals(uuid)) {
                value = hub.readSessionToken();
            } else if (RESULT.equals(uuid)) {
                value = hub.readResult(addressOf(device));
            } else {
                respond(current, device, requestId, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, null);
                return;
            }
            respond(current, device, requestId, BluetoothGatt.GATT_SUCCESS, value);
        }

        @Override
        public void onCharacteristicWriteRequest(BluetoothDevice device, int requestId,
                                                 BluetoothGattCharacteristic characteristic,
                                                 boolean preparedWrite, boolean responseNeeded,
                                                 int offset, byte[] value) {
            BluetoothGattServer current = server;
            if (current == null) {
                return;
            }
            int status = BluetoothGatt.GATT_SUCCESS;
            if (!CHECKIN.equals(characteristic.getUuid()) || preparedWrite || offset != 0) {
                status = BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED;
            } else {
                String id = addressOf(device);
                if (id == null) {
                    status = BluetoothGatt.GATT_FAILURE;
                } else {
                    byte[] frame = value == null ? new byte[0] : value.clone();
                    try {
                        hub.onFrame(id, frame);
                    } catch (ProtocolException e) {
                        status = mapStatus(e.reason);
                    } catch (RuntimeException e) {
                        status = BluetoothGatt.GATT_FAILURE;
                    }
                }
            }
            if (responseNeeded) {
                respond(current, device, requestId, status, null);
            }
        }
    };

    private static int mapStatus(ProtocolException.Reason reason) {
        switch (reason) {
            case TOO_SHORT:
            case BAD_LENGTH:
                return BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH;
            case BAD_VERSION:
            case BAD_TOTAL:
            case OUT_OF_ORDER:
            case TOO_LARGE:
            case TIMEOUT:
            case BUSY:
            case CLOSED:
            default:
                return BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED;
        }
    }

    private static void respond(BluetoothGattServer server, BluetoothDevice device, int requestId,
                                int status, byte[] value) {
        try {
            server.sendResponse(device, requestId, status, 0, value);
        } catch (RuntimeException ignored) {
            // 设备已断开或权限被撤销时忽略
        }
    }

    private static String addressOf(BluetoothDevice device) {
        if (device == null) {
            return null;
        }
        try {
            return device.getAddress();
        } catch (SecurityException e) {
            return "device-" + device.hashCode();
        }
    }

    private static void closeQuietly(BluetoothGattServer server) {
        try {
            server.close();
        } catch (RuntimeException ignored) {
            // 关闭失败不影响令牌失效
        }
    }

    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty() ? error.getClass().getSimpleName() : message;
    }
}
