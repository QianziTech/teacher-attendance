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

    function showMessage(text, kind) {
        messageBox.textContent = text || '';
        messageBox.className = 'message show ' + (kind || 'info');
    }

    function setBusy(busy) {
        submitBtn.disabled = busy;
        stuNoInput.disabled = busy;
        codeInput.disabled = busy;
        submitBtn.textContent = busy ? '提交中…' : '提交签到';
    }

    if (!/^[0-9a-f]{32}$/.test(token)) {
        showMessage('当前为本地预览模式。路线 A 的蓝牙签到将在后续版本启用；课堂签到请使用教师提供的局域网网址。', 'info');
        submitBtn.disabled = true;
        return;
    }

    form.addEventListener('submit', function (event) {
        event.preventDefault();
        var stuNo = stuNoInput.value.trim();
        var code = codeInput.value.trim();
        if (!stuNo || stuNo.length > 32) {
            showMessage('请输入正确的学号（不超过 32 个字符）。', 'error');
            stuNoInput.focus();
            return;
        }
        if (!/^\d{6}$/.test(code)) {
            showMessage('请输入教师展示的 6 位数字签到码。', 'error');
            codeInput.focus();
            return;
        }

        setBusy(true);
        fetch('/api/checkin', {
            method: 'POST',
            headers: {'Content-Type': 'application/json'},
            body: JSON.stringify({token: token, stuNo: stuNo, code: code})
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
})();