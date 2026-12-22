package com.qtzero.attendance.domain;

public final class WebPageInfo {
    public final long sessionId;
    public final String courseName;
    public final String className;
    public final long startTime;
    public final long lateAfter;
    public final SessionMode mode;
    public final boolean demo;

    public WebPageInfo(long sessionId, String courseName, String className,
                       long startTime, long lateAfter, SessionMode mode, boolean demo) {
        this.sessionId = sessionId;
        this.courseName = courseName;
        this.className = className;
        this.startTime = startTime;
        this.lateAfter = lateAfter;
        this.mode = mode;
        this.demo = demo;
    }
}