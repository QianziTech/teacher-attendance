package com.qtzero.attendance.domain;

import com.qtzero.attendance.data.model.AttendanceRecord;
import com.qtzero.attendance.data.model.AttendanceSession;

import java.util.List;

/**
 * 统一业务层依赖的持久化契约，Android 端由 Repository 实现，JVM 测试使用内存实现。
 */
public interface AttendanceStore {
    AttendanceSession getOngoingSession();

    AttendanceSession getSession(long sessionId);

    long createSessionWithSnapshot(long courseId, long startTime, long lateAfter,
                                   SessionMode mode, boolean demo);

    AutoCheckInOutcome tryAutoCheckIn(long sessionId, String stuNo, Source source, long now);

    void setManualStatus(long sessionId, long studentId, Status status, long now);

    void unlockRecord(long sessionId, long studentId, long now);

    void endSession(long sessionId, long now);

    SessionStat getSessionStat(long sessionId);

    List<AttendanceRecord> listRecords(long sessionId);

    List<StudentStat> getCourseStudentStats(long courseId);

    List<AttendanceSession> listSessions(Long courseId, boolean includeOngoing);
}