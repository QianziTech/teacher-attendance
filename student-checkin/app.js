(function () {
    'use strict';

    function tokenFromPath() {
        var path = window.location.pathname || '';
        if (path.indexOf('/s/') !== 0) {
            return '';
        }
        var rest = path.slice(3);
        var slash = rest.indexOf('/');
        if (slash >= 0) {
            rest = rest.slice(0, slash);
        }
        return rest.trim().toLowerCase();
    }

    var token = tokenFromPath();
    var form = document.getElementById('checkinForm');
    var stuNoInput = document.getElementById('stuNo');
    var codeInput = document.getElementById('code');
    var submitBtn = document.getElementById('submitBtn');
    var messageBox = document.getElementById('message');
    var notice = document.getElementById('btNotice');

    var host = window.location.hostname;
    var isLocalhost = host === 'localhost' || host === '127.0.0.1' || host === '::1';
    var isWebMode = /^[0-9a-f]{32}$/.test(token);
    var isBleMode = !isWebMode && isLocalhost;

    function showMessage(text, kind) {
        messageBox.textContent = text || '';
        messageBox.className = 'message show ' + (kind || 'info');
    }

    function setBusy(busy) {
        submitBtn.disabled = busy;
        stuNoInput.disabled = busy;
        codeInput.disabled = busy;
        submitBtn.textContent = busy ? '提交中…' : (isBleMode ? '通过蓝牙提交签到' : '提交签到');
    }

    function readForm() {
        var stuNo = stuNoInput.value.trim();
        var code = codeInput.value.trim();
        if (!stuNo || stuNo.length > 32) {
            showMessage('请输入正确的学号（不超过 32 个字符）。', 'error');
            stuNoInput.focus();
            return null;
        }
        if (!/^\d{6}$/.test(code)) {
            showMessage('请输入教师展示的 6 位数字签到码。', 'error');
            codeInput.focus();
            return null;
        }
        return {stuNo: stuNo, code: code};
    }

    /* 路线 B：局域网 Web 签到 */
    if (isWebMode) {
        setBusy(false);
        form.addEventListener('submit', function (event) {
            event.preventDefault();
            var payload = readForm();
            if (!payload) {
                return;
            }
            setBusy(true);
            fetch('/api/checkin', {
                method: 'POST',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify({token: token, stuNo: payload.stuNo, code: payload.code})
            }).then(function (response) {
                return response.json().catch(function () {
                    return {ok: false, message: '服务返回异常，请稍后重试'};
                }).then(function (data) {
                    return {status: response.status, data: data};
                });
            }).then(function (result) {
                var data = result.data || {};
                var text = data.message || ('请求失败（HTTP ' + result.status + '）');
                if (result.status === 200 && data.ok) {
                    showMessage(text, data.code === 'ALREADY_CHECKED_IN' ? 'info' : 'success');
                } else {
                    showMessage(text, 'error');
                }
            }).catch(function () {
                showMessage('无法连接教师设备，请确认笔记本与教师设备处于同一局域网后重试。', 'error');
            }).then(function () {
                setBusy(false);
            });
        });
        return;
    }

    /* 既不是教师提供的网址，也不是本机回环地址：提示正确入口 */
    if (!isBleMode) {
        showMessage('请使用教师提供的完整签到网址访问本页面。', 'error');
        submitBtn.disabled = true;
        return;
    }

    /* 路线 A：localhost + Web Bluetooth */
    var ble = window.BleCheckIn;
    var blePanel = document.getElementById('blePanel');
    var bleConnectBtn = document.getElementById('bleConnectBtn');
    var bleStatus = document.getElementById('bleStatus');
    var eyebrow = document.querySelector('.eyebrow');
    var courseName = document.getElementById('courseName');
    var meta = document.querySelector('.meta');
    var hint = document.querySelector('.hint');
    var footer = document.querySelector('.footer');

    if (eyebrow) {
        eyebrow.textContent = '教师考勤 · 路线 A 蓝牙签到';
    }
    if (courseName) {
        courseName.textContent = '蓝牙签到';
    }
    if (meta) {
        meta.hidden = true;
    }
    if (hint) {
        hint.textContent = '请先连接教师蓝牙，再输入学号与教师展示的 6 位签到码。连接成功不等于签到成功。';
    }
    if (footer) {
        footer.innerHTML = '<p>本页面只在本机回环地址运行，不访问互联网。</p>'
            + '<p>页面不会展示其他学生名单，也不会收集密码、证件号或定位信息。</p>';
    }
    if (blePanel) {
        blePanel.hidden = false;
    }
    setBusy(false);
    submitBtn.disabled = true;

    function setBleStatus(text) {
        if (bleStatus) {
            bleStatus.textContent = text;
        }
    }

    function markDisconnected(reason) {
        submitBtn.disabled = true;
        if (bleConnectBtn) {
            bleConnectBtn.textContent = '连接教师蓝牙';
        }
        setBleStatus(reason || '已断开连接；如需再次提交，请重新连接教师蓝牙。');
    }

    if (!ble || !ble.supported()) {
        var why = window.isSecureContext ? '当前浏览器未提供 Web Bluetooth' : '页面不在安全上下文（需 http://127.0.0.1）';
        setBleStatus('无法使用蓝牙签到：' + why);
        submitBtn.disabled = true;
        if (bleConnectBtn) {
            bleConnectBtn.disabled = true;
        }
        if (notice) {
            notice.hidden = false;
            notice.textContent = '请使用 Chrome / Edge 打开 http://127.0.0.1 页面；若浏览器或硬件不支持，'
                + '请改用教师提供的局域网网址（路线 B）或联系教师人工点名。';
        }
        return;
    }

    ble.availability().then(function (available) {
        if (!available) {
            setBleStatus('未检测到可用的蓝牙适配器，请确认系统蓝牙已开启后重试。');
        }
    });

    ble.onDisconnected(function () {
        markDisconnected('教师设备连接已断开，可重新连接后重试。');
    });

    if (bleConnectBtn) {
        bleConnectBtn.addEventListener('click', function () {
            if (ble.isConnected()) {
                ble.disconnect();
                markDisconnected();
                return;
            }
            bleConnectBtn.disabled = true;
            setBleStatus('正在选择教师设备并连接…');
            ble.connect().then(function () {
                setBleStatus('已连接教师蓝牙，场次令牌已获取。请填写学号与签到码后提交。');
                submitBtn.disabled = false;
                bleConnectBtn.textContent = '断开蓝牙';
            }).catch(function (error) {
                markDisconnected('连接失败：' + (error && error.message ? error.message : '未知错误'));
            }).then(function () {
                bleConnectBtn.disabled = false;
            });
        });
    }

    form.addEventListener('submit', function (event) {
        event.preventDefault();
        var payload = readForm();
        if (!payload) {
            return;
        }
        if (!ble.isConnected()) {
            showMessage('请先点击「连接教师蓝牙」并完成连接。', 'error');
            return;
        }
        setBusy(true);
        ble.submit(payload).then(function (result) {
            var kind = result.ok ? (result.resultCode === 3 ? 'info' : 'success') : 'error';
            showMessage(result.message + '（共 ' + result.frameCount + ' 帧）', kind);
            // 显示真实结果后主动断连，释放教师端连接数
            ble.disconnect();
            markDisconnected();
        }).catch(function (error) {
            showMessage('蓝牙提交失败：' + (error && error.message ? error.message : '未知错误')
                + '。请重新连接教师蓝牙后重试。', 'error');
            ble.disconnect();
            markDisconnected();
        }).then(function () {
            setBusy(false);
            submitBtn.disabled = true;
        });
    });

    window.addEventListener('beforeunload', function () {
        ble.disconnect();
    });
})();
