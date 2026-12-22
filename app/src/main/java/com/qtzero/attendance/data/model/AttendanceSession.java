package com.qtzero.attendance.data.model;

import com.qtzero.attendance.domain.SessionMode;
import com.qtzero.attendance.domain.SessionStatus;

public final class AttendanceSession {
    public final long id;
    public final long courseId;
    public final String courseName;
    public final String className;
    public final long startTime;
    public final long lateAfter;
    public final long endTime;
    public final SessionStatus status;
    public final SessionMode mode;
    public final boolean demo;

    public AttendanceSession(long id, long courseId, String courseName, String className,
                             long startTime, long lateAfter, long endTime,
                             SessionStatus status, SessionMode mode, boolean demo) {
        this.id = id;
        this.courseId = courseId;
        this.courseName = courseName;
        this.className = className;
        this.startTime = startTime;
        this.lateAfter = lateAfter;
        this.endTime = endTime;
        this.status = status;
        this.mode = mode;
        this.demo = demo;
    }

    public boolean ongoing() {
        return status == SessionStatus.ONGOING;
    }
}