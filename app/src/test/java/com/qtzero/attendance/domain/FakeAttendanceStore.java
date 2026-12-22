package com.qtzero.attendance.domain;

import com.qtzero.attendance.data.model.AttendanceRecord;
import com.qtzero.attendance.data.model.AttendanceSession;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JVM 测试用内存存储，契约与 Repository 的自动签到/人工优先语义保持一致。
 */
public final class FakeAttendanceStore implements AttendanceStore {
    public static final long COURSE_ID = 10L;
    public static final long START = 1_700_000_000_000L;
    public static final long LATE_AFTER = START + 10 * 60_000L;

    public static final class Node {
        public long studentId;
        public String stuNo;
        public String name;
        public Status status = Status.ABSENT;
        public Source source = Source.NONE;
        public long checkTime;
        public long updatedAt;
        public boolean manualLock;

        Node(long studentId, String stuNo, String name) {
            this.studentId = studentId;
            this.stuNo = stuNo;
            this.name = name;
        }
    }

    private final List<AttendanceSession> sessions = new ArrayList<>();
    private final Map<Long, List<Node>> records = new LinkedHashMap<>();
    private final Map<Long, List<Node>> students = new LinkedHashMap<>();
    private long nextSessionId = 1L;

    public long lastLateAfter;
    public SessionMode lastMode;
    public boolean lastDemo;
    public boolean throwOnAutoCheckIn;

    public FakeAttendanceStore() {
        addStudent(1L, "2023001", "张三");
        addStudent(2L, "2023002", "李四");
        addStudent(3L, "2023003", "王五");
        createSessionInternal(COURSE_ID, "软件测试", "软件2301", START, LATE_AFTER, SessionMode.WEB, false);
    }

    public long addStudent(long studentId, String stuNo, String name) {
        List<Node> list = students.computeIfAbsent(COURSE_ID, k -> new ArrayList<>());
        list.add(new Node(studentId, stuNo, name));
        return studentId;
    }

    public Node node(long sessionId, String stuNo) {
        List<Node> list = records.get(sessionId);
        if (list != null) {
            for (Node n : list) {
                if (n.stuNo.equals(stuNo)) {
                    return n;
                }
            }
        }
        return null;
    }

    private AttendanceSession createSessionInternal(long courseId, String courseName, String className,
                                                    long start, long lateAfter, SessionMode mode, boolean demo) {
        long id = nextSessionId++;
        AttendanceSession s = new AttendanceSession(id, courseId, courseName, className,
                start, lateAfter, 0L, SessionStatus.ONGOING, mode, demo);
        sessions.add(s);
        List<Node> roster = new ArrayList<>();
        List<Node> courseStudents = students.get(courseId);
        if (courseStudents != null) {
            for (Node student : courseStudents) {
                roster.add(new Node(student.studentId, student.stuNo, student.name));
            }
        }
        records.put(id, roster);
        return s;
    }

    private AttendanceSession replace(AttendanceSession old, SessionStatus status, long endTime) {
        AttendanceSession s = new AttendanceSession(old.id, old.courseId, old.courseName, old.className,
                old.startTime, old.lateAfter, endTime, status, old.mode, old.demo);
        for (int i = 0; i < sessions.size(); i++) {
            if (sessions.get(i).id == old.id) {
                sessions.set(i, s);
                break;
            }
        }
        return s;
    }

    @Override
    public synchronized AttendanceSession getOngoingSession() {
        for (int i = sessions.size() - 1; i >= 0; i--) {
            if (sessions.get(i).ongoing()) {
                return sessions.get(i);
            }
        }
        return null;
    }

    @Override
    public synchronized AttendanceSession getSession(long sessionId) {
        for (AttendanceSession s : sessions) {
            if (s.id == sessionId) {
                return s;
            }
        }
        return null;
    }

    @Override
    public synchronized long createSessionWithSnapshot(long courseId, long startTime, long lateAfter,
                                          SessionMode mode, boolean demo) {
        lastLateAfter = lateAfter;
        lastMode = mode;
        lastDemo = demo;
        return createSessionInternal(courseId, "软件测试", "软件2301", startTime, lateAfter, mode, demo).id;
    }

    @Override
    public synchronized AutoCheckInOutcome tryAutoCheckIn(long sessionId, String stuNo, Source source, long now) {
        if (throwOnAutoCheckIn) {
            throw new IllegalStateException("simulated database failure");
        }
        AttendanceSession session = getSession(sessionId);
        if (session == null || !session.ongoing()) {
            return AutoCheckInOutcome.error(ResultCode.SESSION_CLOSED);
        }
        Node n = node(sessionId, stuNo);
        if (n == null) {
            return AutoCheckInOutcome.error(ResultCode.NOT_IN_ROSTER);
        }
        if (n.status == Status.ABSENT && n.source == Source.NONE && !n.manualLock) {
            Status status = SessionPolicy.statusFor(now, session.lateAfter);
            n.status = status;
            n.source = source;
            n.checkTime = now;
            n.updatedAt = now;
            return AutoCheckInOutcome.of(status == Status.PRESENT ? ResultCode.OK_PRESENT : ResultCode.OK_LATE, status);
        }
        if (n.status == Status.PRESENT || n.status == Status.LATE) {
            return AutoCheckInOutcome.of(ResultCode.ALREADY_CHECKED_IN, n.status);
        }
        if (n.source == Source.WEB || n.source == Source.BLE) {
            return AutoCheckInOutcome.of(ResultCode.ALREADY_CHECKED_IN, n.status);
        }
        return AutoCheckInOutcome.of(ResultCode.NEEDS_TEACHER, n.status);
    }

    @Override
    public synchronized void setManualStatus(long sessionId, long studentId, Status status, long now) {
        List<Node> list = records.get(sessionId);
        if (list != null) {
            for (Node n : list) {
                if (n.studentId == studentId) {
                    n.status = status;
                    n.source = Source.MANUAL;
                    n.manualLock = true;
                    n.updatedAt = now;
                    n.checkTime = status.countsAsAttended() ? now : 0L;
                }
            }
        }
    }

    @Override
    public synchronized void unlockRecord(long sessionId, long studentId, long now) {
        List<Node> list = records.get(sessionId);
        if (list != null) {
            for (Node n : list) {
                if (n.studentId == studentId && n.status == Status.ABSENT
                        && n.source == Source.MANUAL && n.manualLock) {
                    n.source = Source.NONE;
                    n.manualLock = false;
                    n.updatedAt = now;
                }
            }
        }
    }

    @Override
    public synchronized void endSession(long sessionId, long now) {
        AttendanceSession s = getSession(sessionId);
        if (s != null && s.ongoing()) {
            replace(s, SessionStatus.ENDED, now);
        }
    }

    @Override
    public SessionStat getSessionStat(long sessionId) {
        int present = 0, late = 0, leave = 0, absent = 0;
        List<Node> list = records.get(sessionId);
        if (list != null) {
            for (Node n : list) {
                switch (n.status) {
                    case PRESENT:
                        present++;
                        break;
                    case LATE:
                        late++;
                        break;
                    case LEAVE:
                        leave++;
                        break;
                    default:
                        absent++;
                }
            }
        }
        return new SessionStat(present, late, leave, absent);
    }

    @Override
    public List<AttendanceRecord> listRecords(long sessionId) {
        List<AttendanceRecord> out = new ArrayList<>();
        List<Node> list = records.get(sessionId);
        if (list != null) {
            long id = 1L;
            for (Node n : list) {
                out.add(new AttendanceRecord(id++, sessionId, n.studentId, n.stuNo, n.name,
                        n.status, n.source, n.checkTime, n.updatedAt, n.manualLock));
            }
        }
        return out;
    }

    @Override
    public List<StudentStat> getCourseStudentStats(long courseId) {
        List<StudentStat> out = new ArrayList<>();
        List<Node> roster = students.get(courseId);
        if (roster == null) {
            return out;
        }
        for (Node student : roster) {
            int present = 0, late = 0, leave = 0, absent = 0, total = 0;
            for (AttendanceSession s : sessions) {
                if (s.courseId != courseId || s.ongoing() || s.demo) {
                    continue;
                }
                total++;
                Node n = node(s.id, student.stuNo);
                if (n == null) {
                    continue;
                }
                switch (n.status) {
                    case PRESENT:
                        present++;
                        break;
                    case LATE:
                        late++;
                        break;
                    case LEAVE:
                        leave++;
                        break;
                    default:
                        absent++;
                }
            }
            out.add(new StudentStat(student.studentId, student.stuNo, student.name,
                    total, present, late, leave, absent));
        }
        return out;
    }

    @Override
    public List<AttendanceSession> listSessions(Long courseId, boolean includeOngoing) {
        List<AttendanceSession> out = new ArrayList<>();
        for (AttendanceSession s : sessions) {
            if (courseId != null && s.courseId != courseId) {
                continue;
            }
            if (!includeOngoing && s.ongoing()) {
                continue;
            }
            out.add(s);
        }
        return out;
    }

    /** 将首个场次替换为已结束的非演示场次，便于累计统计测试。 */
    public void finishInitialSession(long endTime) {
        AttendanceSession s = getSession(1L);
        if (s != null) {
            replace(s, SessionStatus.ENDED, endTime);
        }
    }
}