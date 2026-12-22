package com.qtzero.attendance;

import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.SessionMode;
import com.qtzero.attendance.web.WebEntryManager;
import com.qtzero.attendance.web.WebStartResult;

/**
 * 场次与入口生命周期协调：结束场次时先停 Web 服务，再结束数据库场次并清空令牌。
 */
public final class AttendanceCoordinator {
    private final AttendanceService service;
    private final WebEntryManager webEntryManager;

    public AttendanceCoordinator(AttendanceService service, WebEntryManager webEntryManager) {
        this.service = service;
        this.webEntryManager = webEntryManager;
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

    public void endSession(long sessionId) {
        webEntryManager.stop();
        service.endSession(sessionId);
    }

    public boolean isWebRunning() {
        return webEntryManager.isRunning();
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

    public boolean stopWebIfRunning() {
        if (webEntryManager.isRunning()) {
            webEntryManager.stop();
            return true;
        }
        return false;
    }
}