/* 路线 A：localhost + Web Bluetooth 客户端。
 * 流程：安全上下文与 API 初筛 → 按专用 Service UUID 选择教师设备 → 连接 GATT →
 * 读 SESSION 令牌 → 按帧协议分片 writeValueWithResponse 提交 CHECKIN → 轮询 RESULT 到终态。
 * 通讯层写入成功不代表签到成功，只有 RESULT 终态才是业务结果。 */
(function () {
    'use strict';

    var SERVICE_UUID = '7c5a3b20-6d8e-4f41-9b7a-2f6d1c8e5a01';
    var SESSION_UUID = '7c5a3b21-6d8e-4f41-9b7a-2f6d1c8e5a01';
    var CHECKIN_UUID = '7c5a3b22-6d8e-4f41-9b7a-2f6d1c8e5a01';
    var RESULT_UUID = '7c5a3b23-6d8e-4f41-9b7a-2f6d1c8e5a01';

    var PROTOCOL_VERSION = 1;
    var HEADER_SIZE = 4;
    var MAX_FRAME_PAYLOAD = 16;
    var MAX_TOTAL_PAYLOAD = 256;
    var SESSION_TOKEN_BYTES = 16;
    var RESULT_FRAME_SIZE = 6;
    var RESULT_POLL_INTERVAL_MS = 300;
    var RESULT_TIMEOUT_MS = 20000;

    var STATE_FINAL = 2;

    var RESULT_OK_PRESENT = 1;
    var RESULT_OK_LATE = 2;
    var RESULT_ALREADY = 3;

    var state = {
        device: null,
        server: null,
        sessionChar: null,
        checkinChar: null,
        resultChar: null,
        token: '',
        busy: false
    };
    var disconnectedListeners = [];

    function toHex(dataView) {
        var out = '';
        for (var i = 0; i < dataView.byteLength; i++) {
            var b = dataView.getUint8(i);
            out += (b < 16 ? '0' : '') + b.toString(16);
        }
        return out;
    }

    function requestId() {
        var bytes = new Uint8Array(16);
        if (window.crypto && window.crypto.getRandomValues) {
            window.crypto.getRandomValues(bytes);
        } else {
            for (var i = 0; i < bytes.length; i++) {
                bytes[i] = Math.floor(Math.random() * 256);
            }
        }
        return toHex(new DataView(bytes.buffer));
    }

    function splitFrames(bytes) {
        var total = Math.ceil(bytes.length / MAX_FRAME_PAYLOAD);
        var frames = [];
        for (var seq = 0; seq < total; seq++) {
            var offset = seq * MAX_FRAME_PAYLOAD;
            var len = Math.min(MAX_FRAME_PAYLOAD, bytes.length - offset);
            var frame = new Uint8Array(HEADER_SIZE + len);
            frame[0] = PROTOCOL_VERSION;
            frame[1] = seq;
            frame[2] = total;
            frame[3] = len;
            frame.set(bytes.subarray(offset, offset + len), HEADER_SIZE);
            frames.push(frame);
        }
        return frames;
    }

    function sleep(ms) {
        return new Promise(function (resolve) {
            window.setTimeout(resolve, ms);
        });
    }

    function describe(resultCode) {
        switch (resultCode) {
            case RESULT_OK_PRESENT:
                return '签到成功';
            case RESULT_OK_LATE:
                return '签到成功（迟到）';
            case RESULT_ALREADY:
                return '您已完成签到，无需重复提交';
            case 4:
                return '该学生状态需由教师处理，请联系教师';
            case 5:
                return '签到码或学号不匹配，请核对后重试';
            case 6:
                return '当前签到入口已关闭或已过期';
            case 7:
                return '提交过于频繁，请稍后重试';
            case 8:
                return '请求格式不正确';
            case 9:
                return '上一条请求尚未完成，请稍后重试';
            case 10:
                return '签到服务暂时不可用，请稍后重试';
            default:
                return '签到服务暂时不可用，请稍后重试';
        }
    }

    function resetState() {
        state.device = null;
        state.server = null;
        state.sessionChar = null;
        state.checkinChar = null;
        state.resultChar = null;
        state.token = '';
        state.busy = false;
    }

    function notifyDisconnected() {
        for (var i = 0; i < disconnectedListeners.length; i++) {
            try {
                disconnectedListeners[i]();
            } catch (e) {
                /* 监听器异常不影响其余回调 */
            }
        }
    }

    function supported() {
        return !!(window.isSecureContext && navigator.bluetooth && navigator.bluetooth.requestDevice);
    }

    function availability() {
        if (!navigator.bluetooth) {
            return Promise.resolve(false);
        }
        if (typeof navigator.bluetooth.getAvailability === 'function') {
            return navigator.bluetooth.getAvailability().catch(function () {
                return true;
            });
        }
        return Promise.resolve(true);
    }

    function isConnected() {
        return !!(state.device && state.device.gatt && state.device.gatt.connected && state.checkinChar);
    }

    function connect() {
        if (!supported()) {
            return Promise.reject(new Error('当前浏览器或页面不支持 Web Bluetooth'));
        }
        if (isConnected()) {
            return Promise.resolve({token: state.token, reused: true});
        }
        return navigator.bluetooth.requestDevice({filters: [{services: [SERVICE_UUID]}]})
            .then(function (device) {
                state.device = device;
                device.addEventListener('gattserverdisconnected', function () {
                    resetState();
                    notifyDisconnected();
                });
                return device.gatt.connect();
            })
            .then(function (server) {
                state.server = server;
                return server.getPrimaryService(SERVICE_UUID);
            })
            .then(function (service) {
                return Promise.all([
                    service.getCharacteristic(SESSION_UUID),
                    service.getCharacteristic(CHECKIN_UUID),
                    service.getCharacteristic(RESULT_UUID)
                ]);
            })
            .then(function (chars) {
                state.sessionChar = chars[0];
                state.checkinChar = chars[1];
                state.resultChar = chars[2];
                return state.sessionChar.readValue();
            })
            .then(function (value) {
                if (value.byteLength !== SESSION_TOKEN_BYTES) {
                    throw new Error('教师端蓝牙入口未开启或已关闭');
                }
                state.token = toHex(value);
                return {token: state.token, reused: false};
            })
            .catch(function (error) {
                disconnect();
                throw error;
            });
    }

    function pollResult() {
        var deadline = Date.now() + RESULT_TIMEOUT_MS;
        function readOnce() {
            return state.resultChar.readValue().then(function (value) {
                if (value.byteLength === RESULT_FRAME_SIZE && value.getUint8(0) === PROTOCOL_VERSION
                    && value.getUint8(2) === STATE_FINAL) {
                    var resultCode = value.getUint8(3);
                    return {
                        done: true,
                        resultCode: resultCode,
                        status: value.getUint8(4),
                        requestSeq: value.getUint8(1),
                        message: describe(resultCode),
                        ok: resultCode === RESULT_OK_PRESENT || resultCode === RESULT_OK_LATE
                            || resultCode === RESULT_ALREADY
                    };
                }
                if (Date.now() >= deadline) {
                    return {
                        done: true,
                        resultCode: 0,
                        status: 0,
                        requestSeq: 0,
                        message: '等待教师端结果超时，请重新连接后重试',
                        ok: false,
                        timeout: true
                    };
                }
                return sleep(RESULT_POLL_INTERVAL_MS).then(readOnce);
            });
        }
        return readOnce();
    }

    function submit(payload) {
        if (!isConnected()) {
            return Promise.reject(new Error('尚未连接教师蓝牙'));
        }
        if (state.busy) {
            return Promise.reject(new Error('上一条请求尚未完成'));
        }
        var json = JSON.stringify({
            token: state.token,
            stuNo: payload.stuNo,
            code: payload.code,
            requestId: requestId()
        });
        var bytes = new TextEncoder().encode(json);
        if (bytes.length === 0 || bytes.length > MAX_TOTAL_PAYLOAD) {
            return Promise.reject(new Error('请求内容超过 256 字节上限'));
        }
        var frames = splitFrames(bytes);
        state.busy = true;
        var chain = Promise.resolve();
        frames.forEach(function (frame) {
            chain = chain.then(function () {
                return state.checkinChar.writeValueWithResponse(frame);
            });
        });
        return chain
            .then(pollResult)
            .then(function (result) {
                result.frameCount = frames.length;
                return result;
            })
            .finally(function () {
                state.busy = false;
            });
    }

    function disconnect() {
        try {
            if (state.device && state.device.gatt && state.device.gatt.connected) {
                state.device.gatt.disconnect();
            }
        } catch (e) {
            /* 断开失败不影响页面继续使用 */
        }
        resetState();
    }

    function onDisconnected(listener) {
        if (typeof listener === 'function') {
            disconnectedListeners.push(listener);
        }
    }

    window.BleCheckIn = {
        supported: supported,
        availability: availability,
        isConnected: isConnected,
        connect: connect,
        submit: submit,
        disconnect: disconnect,
        onDisconnected: onDisconnected,
        describe: describe
    };
})();
