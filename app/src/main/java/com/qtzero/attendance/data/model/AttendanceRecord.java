package com.qtzero.attendance.data.model;

import com.qtzero.attendance.domain.Source;
import com.qtzero.attendance.domain.Status;

public final class AttendanceRecord {
    public final long id;
    public final long sessionId;
    public final long studentId;
    public final String stuNoSnapshot;
    public final String nameSnapshot;
    public final Status status;
    public final Source source;
    public final long checkTime;
    public final long updatedAt;
    public final boolean manualLock;

    public AttendanceRecord(long id, long sessionId, long studentId, String stuNoSnapshot,
                            String nameSnapshot, Status status, Source source,
                            long checkTime, long updatedAt, boolean manualLock) {
        this.id = id;
        this.sessionId = sessionId;
        this.studentId = studentId;
        this.stuNoSnapshot = stuNoSnapshot;
        this.nameSnapshot = nameSnapshot;
        this.status = status;
        this.source = source;
        this.checkTime = checkTime;
        this.updatedAt = updatedAt;
        this.manualLock = manualLock;
    }

    public boolean hasCheckTime() {
        return checkTime > 0L;
    }

    public boolean isRevokedLock() {
        return status == Status.ABSENT && source == Source.MANUAL && manualLock;
    }

    public boolean canRevoke() {
        return status != Status.ABSENT || source != Source.NONE;
    }
}