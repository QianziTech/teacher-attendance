package com.qtzero.attendance;

import com.qtzero.attendance.ble.BleEntryManager;
import com.qtzero.attendance.ble.BleStartResult;
import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.SessionMode;
import com.qtzero.attendance.web.WebEntryManager;
import com.qtzero.attendance.web.WebStartResult;

/**
 * 场次与入口生命周期协调：Web 与 BLE 入口独立启停；结束场次时先停两个入口，再结束数据库场次并清空令牌。
 */
public final class AttendanceCoordinator {
    public static final class EntryStopSummary {
        public final boolean webStopped;
        public final boolean bleStopped;

        EntryStopSummary(boolean webStopped, boolean bleStopped) {
            this.webStopped = webStopped;
            this.bleStopped = bleStopped;
        }

        public boolean any() {
            return webStopped || bleStopped;
        }
    }

    private final AttendanceService service;
    private final WebEntryManager webEntryManager;
    private final BleEntryManager bleEntryManager;

    public AttendanceCoordinator(AttendanceService service, WebEntryManager webEntryManager,
                                 BleEntryManager bleEntryManager) {
        this.service = service;
        this.webEntryManager = webEntryManager;
        this.bleEntryManager = bleEntryManager;
    }

    public long createSession(long courseId, int lateMinutes, SessionMode mode) {
        return service.createSession(courseId, lateMinutes, mode, false);
    }

    public WebStartResult startWeb(long sessionId, int port) {
        return webEntryManager.start(sessionId, port);
    }

    public void stopWeb() {
        webEntryManager.stop();
    }

    public BleStartResult startBle(long sessionId) {
        return bleEntryManager.start(sessionId);
    }

    public void stopBle() {
        bleEntryManager.stop();
    }

    public void endSession(long sessionId) {
        webEntryManager.stop();
        bleEntryManager.stop();
        service.endSession(sessionId);
    }

    public boolean isWebRunning() {
        return webEntryManager.isRunning();
    }

    public boolean isBleRunning() {
        return bleEntryManager.isRunning();
    }

    public String getBleStatusText() {
        return bleEntryManager.getStatusText();
    }

    public int getBleConnectedCount() {
        return bleEntryManager.getConnectedCount();
    }

    public String getWebPrimaryUrl() {
        return webEntryManager.getPrimaryUrl();
    }

    public String getWebLocalUrl() {
        return webEntryManager.getLocalUrl();
    }

    public int getWebPort() {
        return webEntryManager.getPort();
    }

    /** 应用退到后台时调用：停止仍在运行的入口并返回停用了哪些。 */
    public EntryStopSummary stopEntriesIfRunning() {
        boolean web = false;
        boolean ble = false;
        if (webEntryManager.isRunning()) {
            webEntryManager.stop();
            web = true;
        }
        if (bleEntryManager.isRunning()) {
            bleEntryManager.stop();
            ble = true;
        }
        return new EntryStopSummary(web, ble);
    }
}
