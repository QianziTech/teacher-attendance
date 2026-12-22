/* 路线 A Web Bluetooth 逻辑占位：当前版本仅提示 localhost 预览模式。 */
(function () {
    'use strict';

    var host = window.location.hostname;
    var isLocalhost = host === 'localhost' || host === '127.0.0.1' || host === '::1';
    var notice = document.getElementById('btNotice');
    if (notice && isLocalhost) {
        notice.hidden = false;
    }

    // 路线 A 将在此处实现：
    // 1. window.isSecureContext、navigator.bluetooth、getAvailability() 初筛
    // 2. navigator.bluetooth.requestDevice({ filters: [{ services: [SERVICE_UUID] }] })
    // 3. 连接 GATT、读取 SESSION、分片写入 CHECKIN、轮询 RESULT、断连重试
})();