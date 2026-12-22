package com.qtzero.attendance.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteConstraintException;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import com.qtzero.attendance.data.model.AttendanceRecord;
import com.qtzero.attendance.data.model.AttendanceSession;
import com.qtzero.attendance.data.model.Course;
import com.qtzero.attendance.data.model.SessionExportRow;
import com.qtzero.attendance.data.model.Student;
import com.qtzero.attendance.domain.AttendanceStore;
import com.qtzero.attendance.domain.AutoCheckInOutcome;
import com.qtzero.attendance.domain.ResultCode;
import com.qtzero.attendance.domain.SessionMode;
import com.qtzero.attendance.domain.SessionPolicy;
import com.qtzero.attendance.domain.SessionStat;
import com.qtzero.attendance.domain.SessionStatus;
import com.qtzero.attendance.domain.Source;
import com.qtzero.attendance.domain.Status;
import com.qtzero.attendance.domain.StudentStat;
import com.qtzero.attendance.util.TimeFmt;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 唯一持久化入口：所有写操作同步化并在事务内重新校验状态。
 */
public final class Repository implements AttendanceStore {
    public static final String DEMO_COURSE_NAME = "C++ 小班演示课";

    private static final String[] DEMO_STU_NOS = {
            "2026001", "2026002", "2026003", "2026004", "2026005",
            "2026006", "2026007", "2026008", "2026009", "2026010"
    };
    private static final String[] DEMO_NAMES = {
            "林晨", "周雨桐", "陈子昂", "许嘉禾", "沈思远",
            "顾明哲", "宋知夏", "韩奕辰", "唐可欣", "赵一诺"
    };

    private final DbHelper helper;

    public Repository(Context context) {
        this.helper = new DbHelper(context.getApplicationContext());
    }

    // ---------------------------------------------------------------- 课程

    public synchronized List<Course> listCourses(boolean includeArchived) {
        SQLiteDatabase db = helper.getReadableDatabase();
        String sql = "SELECT _id, name, class_name, room, time, active FROM course"
                + (includeArchived ? "" : " WHERE active=1")
                + " ORDER BY active DESC, name COLLATE NOCASE, _id ASC";
        List<Course> out = new ArrayList<>();
        try (Cursor c = db.rawQuery(sql, null)) {
            while (c.moveToNext()) {
                out.add(readCourse(c));
            }
        }
        return out;
    }

    public synchronized Course getCourse(long id) {
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT _id, name, class_name, room, time, active FROM course WHERE _id=?",
                new String[]{String.valueOf(id)})) {
            return c.moveToFirst() ? readCourse(c) : null;
        }
    }

    public synchronized long createCourse(String name, String className, String room, String time) {
        String n = requireText(name, "课程名称不能为空");
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("name", n);
        cv.put("class_name", safe(className));
        cv.put("room", safe(room));
        cv.put("time", safe(time));
        cv.put("active", 1);
        return db.insertOrThrow("course", null, cv);
    }

    public synchronized void updateCourse(long id, String name, String className, String room, String time) {
        String n = requireText(name, "课程名称不能为空");
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("name", n);
        cv.put("class_name", safe(className));
        cv.put("room", safe(room));
        cv.put("time", safe(time));
        int rows = db.update("course", cv, "_id=?", new String[]{String.valueOf(id)});
        if (rows != 1) {
            throw new IllegalArgumentException("课程不存在");
        }
    }

    public synchronized void setCourseActive(long id, boolean active) {
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("active", active ? 1 : 0);
        int rows = db.update("course", cv, "_id=?", new String[]{String.valueOf(id)});
        if (rows != 1) {
            throw new IllegalArgumentException("课程不存在");
        }
    }

    public synchronized int getMemberCount(long courseId) {
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT COUNT(*) FROM course_student cs JOIN student s ON s._id=cs.student_id "
                        + "WHERE cs.course_id=? AND cs.active=1 AND s.active=1",
                new String[]{String.valueOf(courseId)})) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public synchronized List<Student> listActiveMembers(long courseId) {
        SQLiteDatabase db = helper.getReadableDatabase();
        List<Student> out = new ArrayList<>();
        try (Cursor c = db.rawQuery(
                "SELECT s._id, s.stu_no, s.name, s.active FROM course_student cs "
                        + "JOIN student s ON s._id=cs.student_id "
                        + "WHERE cs.course_id=? AND cs.active=1 AND s.active=1 ORDER BY s.stu_no",
                new String[]{String.valueOf(courseId)})) {
            while (c.moveToNext()) {
                out.add(readStudent(c));
            }
        }
        return out;
    }

    public synchronized void setCourseMembers(long courseId, Set<Long> selectedStudentIds) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            Map<Long, Integer> existing = new HashMap<>();
            try (Cursor c = db.rawQuery(
                    "SELECT student_id, active FROM course_student WHERE course_id=?",
                    new String[]{String.valueOf(courseId)})) {
                while (c.moveToNext()) {
                    existing.put(c.getLong(0), c.getInt(1));
                }
            }
            Set<Long> selected = selectedStudentIds == null ? new HashSet<>() : selectedStudentIds;
            for (Map.Entry<Long, Integer> entry : existing.entrySet()) {
                int desired = selected.contains(entry.getKey()) ? 1 : 0;
                if (entry.getValue() != desired) {
                    ContentValues cv = new ContentValues();
                    cv.put("active", desired);
                    db.update("course_student", cv, "course_id=? AND student_id=?",
                            new String[]{String.valueOf(courseId), String.valueOf(entry.getKey())});
                }
            }
            for (Long studentId : selected) {
                if (!existing.containsKey(studentId)) {
                    ContentValues cv = new ContentValues();
                    cv.put("course_id", courseId);
                    cv.put("student_id", studentId);
                    cv.put("active", 1);
                    db.insertOrThrow("course_student", null, cv);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    // ---------------------------------------------------------------- 学生

    public synchronized List<Student> listStudents(boolean includeArchived) {
        SQLiteDatabase db = helper.getReadableDatabase();
        String sql = "SELECT _id, stu_no, name, active FROM student"
                + (includeArchived ? "" : " WHERE active=1")
                + " ORDER BY active DESC, stu_no COLLATE NOCASE, _id ASC";
        List<Student> out = new ArrayList<>();
        try (Cursor c = db.rawQuery(sql, null)) {
            while (c.moveToNext()) {
                out.add(readStudent(c));
            }
        }
        return out;
    }

    public synchronized List<Student> listAllActiveStudents() {
        return listStudents(false);
    }

    public synchronized long createStudent(String stuNo, String name) {
        String no = requireText(stuNo, "学号不能为空");
        String n = requireText(name, "姓名不能为空");
        SQLiteDatabase db = helper.getWritableDatabase();
        if (findStudentIdByStuNo(db, no) != null) {
            throw new IllegalArgumentException("学号已存在：" + no);
        }
        ContentValues cv = new ContentValues();
        cv.put("stu_no", no);
        cv.put("name", n);
        cv.put("active", 1);
        try {
            return db.insertOrThrow("student", null, cv);
        } catch (SQLiteConstraintException e) {
            throw new IllegalArgumentException("学号已存在：" + no);
        }
    }

    public synchronized void updateStudent(long id, String stuNo, String name) {
        String no = requireText(stuNo, "学号不能为空");
        String n = requireText(name, "姓名不能为空");
        SQLiteDatabase db = helper.getWritableDatabase();
        try (Cursor c = db.rawQuery("SELECT _id FROM student WHERE stu_no=? AND _id<>?",
                new String[]{no, String.valueOf(id)})) {
            if (c.moveToFirst()) {
                throw new IllegalArgumentException("学号已存在：" + no);
            }
        }
        ContentValues cv = new ContentValues();
        cv.put("stu_no", no);
        cv.put("name", n);
        int rows = db.update("student", cv, "_id=?", new String[]{String.valueOf(id)});
        if (rows != 1) {
            throw new IllegalArgumentException("学生不存在");
        }
    }

    public synchronized void setStudentActive(long id, boolean active) {
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("active", active ? 1 : 0);
        int rows = db.update("student", cv, "_id=?", new String[]{String.valueOf(id)});
        if (rows != 1) {
            throw new IllegalArgumentException("学生不存在");
        }
    }

    /**
     * 导入 10 名演示学生；已存在学号则跳过新建。courseId 非空时同时加入该课程名单。
     */
    public synchronized int importDemoStudents(Long courseId) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        int inserted = 0;
        try {
            for (int i = 0; i < DEMO_STU_NOS.length; i++) {
                String no = DEMO_STU_NOS[i];
                Long id = findStudentIdByStuNo(db, no);
                if (id == null) {
                    ContentValues cv = new ContentValues();
                    cv.put("stu_no", no);
                    cv.put("name", DEMO_NAMES[i]);
                    cv.put("active", 1);
                    id = db.insertOrThrow("student", null, cv);
                    inserted++;
                }
                if (courseId != null) {
                    linkCourseStudent(db, courseId, id);
                }
            }
            db.setTransactionSuccessful();
            return inserted;
        } finally {
            db.endTransaction();
        }
    }

    public synchronized long createDemoSetup() {
        SQLiteDatabase db = helper.getReadableDatabase();
        Long existingId = null;
        try (Cursor c = db.rawQuery(
                "SELECT _id FROM course WHERE name=? AND active=1 ORDER BY _id ASC LIMIT 1",
                new String[]{DEMO_COURSE_NAME})) {
            if (c.moveToFirst()) {
                existingId = c.getLong(0);
            }
        }
        long courseId;
        if (existingId != null) {
            courseId = existingId;
        } else {
            courseId = createCourse(DEMO_COURSE_NAME, "2026 秋季 C++ 小班", "实训楼 302", "周六 09:00-11:00");
        }
        importDemoStudents(courseId);
        return courseId;
    }

    // ---------------------------------------------------------------- 场次

    @Override
    public synchronized List<AttendanceSession> listSessions(Long courseId, boolean includeOngoing) {
        SQLiteDatabase db = helper.getReadableDatabase();
        StringBuilder sql = new StringBuilder(
                "SELECT s._id, s.course_id, s.start_time, s.late_after, s.end_time, s.status, s.mode, "
                        + "s.is_demo, COALESCE(c.name,'') AS course_name, COALESCE(c.class_name,'') AS class_name "
                        + "FROM attendance_session s LEFT JOIN course c ON c._id=s.course_id WHERE 1=1");
        List<String> args = new ArrayList<>();
        if (courseId != null) {
            sql.append(" AND s.course_id=?");
            args.add(String.valueOf(courseId));
        }
        if (!includeOngoing) {
            sql.append(" AND s.status='ended'");
        }
        sql.append(" ORDER BY s.start_time DESC, s._id DESC");
        List<AttendanceSession> out = new ArrayList<>();
        try (Cursor c = db.rawQuery(sql.toString(), args.toArray(new String[0]))) {
            while (c.moveToNext()) {
                out.add(readSession(c));
            }
        }
        return out;
    }

    @Override
    public synchronized AttendanceSession getOngoingSession() {
        SQLiteDatabase db = helper.getReadableDatabase();
        String sql = sessionSelectSql() + " WHERE s.status='ongoing' ORDER BY s._id DESC LIMIT 1";
        try (Cursor c = db.rawQuery(sql, null)) {
            return c.moveToFirst() ? readSession(c) : null;
        }
    }

    @Override
    public synchronized AttendanceSession getSession(long sessionId) {
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.rawQuery(sessionSelectSql() + " WHERE s._id=?",
                new String[]{String.valueOf(sessionId)})) {
            return c.moveToFirst() ? readSession(c) : null;
        }
    }

    @Override
    public synchronized long createSessionWithSnapshot(long courseId, long startTime, long lateAfter,
                                                       SessionMode mode, boolean demo) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            try (Cursor c = db.rawQuery("SELECT active FROM course WHERE _id=?",
                    new String[]{String.valueOf(courseId)})) {
                if (!c.moveToFirst()) {
                    throw new IllegalStateException("课程不存在");
                }
                if (c.getInt(0) != 1) {
                    throw new IllegalStateException("课程已归档，不能创建场次");
                }
            }
            try (Cursor c = db.rawQuery(
                    "SELECT _id FROM attendance_session WHERE status='ongoing' LIMIT 1", null)) {
                if (c.moveToFirst()) {
                    throw new IllegalStateException("已有进行中的场次，请先结束当前场次");
                }
            }
            List<MemberSnapshot> members = new ArrayList<>();
            try (Cursor c = db.rawQuery(
                    "SELECT st._id, st.stu_no, st.name FROM course_student cs "
                            + "JOIN student st ON st._id=cs.student_id "
                            + "WHERE cs.course_id=? AND cs.active=1 AND st.active=1 ORDER BY st.stu_no",
                    new String[]{String.valueOf(courseId)})) {
                while (c.moveToNext()) {
                    members.add(new MemberSnapshot(c.getLong(0), c.getString(1), c.getString(2)));
                }
            }
            if (members.isEmpty()) {
                throw new IllegalStateException("课程名单为空，请先添加成员");
            }

            ContentValues sessionCv = new ContentValues();
            sessionCv.put("course_id", courseId);
            sessionCv.put("start_time", startTime);
            sessionCv.put("late_after", lateAfter);
            sessionCv.putNull("end_time");
            sessionCv.put("status", SessionStatus.ONGOING.code);
            sessionCv.put("mode", (mode == null ? SessionMode.MANUAL : mode).code);
            sessionCv.put("is_demo", demo ? 1 : 0);
            long sessionId = db.insertOrThrow("attendance_session", null, sessionCv);

            for (MemberSnapshot m : members) {
                ContentValues rv = new ContentValues();
                rv.put("session_id", sessionId);
                rv.put("student_id", m.id);
                rv.put("stu_no_snapshot", m.stuNo);
                rv.put("name_snapshot", m.name);
                rv.put("status", Status.ABSENT.code);
                rv.put("source", Source.NONE.code);
                rv.putNull("check_time");
                rv.put("updated_at", startTime);
                rv.put("manual_lock", 0);
                db.insertOrThrow("attendance_record", null, rv);
            }
            db.setTransactionSuccessful();
            return sessionId;
        } finally {
            db.endTransaction();
        }
    }

    @Override
    public synchronized void endSession(long sessionId, long now) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            try (Cursor c = db.rawQuery("SELECT status FROM attendance_session WHERE _id=?",
                    new String[]{String.valueOf(sessionId)})) {
                if (!c.moveToFirst()) {
                    throw new IllegalArgumentException("场次不存在");
                }
                if (SessionStatus.ENDED.code.equals(c.getString(0))) {
                    db.setTransactionSuccessful();
                    return;
                }
            }
            SQLiteStatement stmt = db.compileStatement(
                    "UPDATE attendance_session SET status='ended', end_time=? "
                            + "WHERE _id=? AND status='ongoing'");
            try {
                stmt.bindLong(1, now);
                stmt.bindLong(2, sessionId);
                int rows = stmt.executeUpdateDelete();
                if (rows != 1) {
                    throw new IllegalStateException("场次状态已变化，请刷新后重试");
                }
            } finally {
                stmt.close();
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    // ---------------------------------------------------------------- 考勤记录

    @Override
    public synchronized AutoCheckInOutcome tryAutoCheckIn(long sessionId, String stuNo,
                                                         Source source, long now) {
        if (source != Source.WEB && source != Source.BLE) {
            return AutoCheckInOutcome.error(ResultCode.BAD_REQUEST);
        }
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            long lateAfter;
            String sessionStatus;
            try (Cursor c = db.rawQuery(
                    "SELECT status, late_after FROM attendance_session WHERE _id=?",
                    new String[]{String.valueOf(sessionId)})) {
                if (!c.moveToFirst()) {
                    return AutoCheckInOutcome.error(ResultCode.SESSION_CLOSED);
                }
                sessionStatus = c.getString(0);
                lateAfter = c.getLong(1);
            }
            if (!SessionStatus.ONGOING.code.equals(sessionStatus)) {
                return AutoCheckInOutcome.error(ResultCode.SESSION_CLOSED);
            }

            AttendanceRecord record = findRecord(db, sessionId, stuNo);
            if (record == null) {
                return AutoCheckInOutcome.error(ResultCode.NOT_IN_ROSTER);
            }
            if (record.manualLock || record.status == Status.LEAVE) {
                return AutoCheckInOutcome.error(ResultCode.NEEDS_TEACHER);
            }
            if (record.status != Status.ABSENT || record.source != Source.NONE) {
                if ((record.status == Status.PRESENT || record.status == Status.LATE)
                        && (record.source == Source.WEB || record.source == Source.BLE)) {
                    return AutoCheckInOutcome.of(ResultCode.ALREADY_CHECKED_IN, record.status);
                }
                return AutoCheckInOutcome.error(ResultCode.NEEDS_TEACHER);
            }

            Status newStatus = SessionPolicy.statusFor(now, lateAfter);
            SQLiteStatement stmt = db.compileStatement(
                    "UPDATE attendance_record SET status=?, source=?, check_time=?, updated_at=? "
                            + "WHERE session_id=? AND student_id=? "
                            + "AND status='absent' AND source='none' AND manual_lock=0");
            int rows;
            try {
                stmt.bindString(1, newStatus.code);
                stmt.bindString(2, source.code);
                stmt.bindLong(3, now);
                stmt.bindLong(4, now);
                stmt.bindLong(5, sessionId);
                stmt.bindLong(6, record.studentId);
                rows = stmt.executeUpdateDelete();
            } finally {
                stmt.close();
            }
            if (rows == 1) {
                db.setTransactionSuccessful();
                return AutoCheckInOutcome.of(
                        newStatus == Status.PRESENT ? ResultCode.OK_PRESENT : ResultCode.OK_LATE,
                        newStatus);
            }

            AttendanceRecord latest = findRecord(db, sessionId, stuNo);
            if (latest == null) {
                return AutoCheckInOutcome.error(ResultCode.NOT_IN_ROSTER);
            }
            if (!latest.manualLock && (latest.status == Status.PRESENT || latest.status == Status.LATE)
                    && (latest.source == Source.WEB || latest.source == Source.BLE)) {
                return AutoCheckInOutcome.of(ResultCode.ALREADY_CHECKED_IN, latest.status);
            }
            return AutoCheckInOutcome.error(ResultCode.NEEDS_TEACHER);
        } finally {
            db.endTransaction();
        }
    }

    @Override
    public synchronized void setManualStatus(long sessionId, long studentId, Status status, long now) {
        if (status == null) {
            throw new IllegalArgumentException("状态不能为空");
        }
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            requireOngoing(db, sessionId, "场次已结束，不能修改考勤");
            AttendanceRecord record = findRecordById(db, sessionId, studentId);
            if (record == null) {
                throw new IllegalArgumentException("考勤记录不存在");
            }
            Long checkTime = status.countsAsAttended() ? Long.valueOf(now) : null;

            SQLiteStatement stmt = db.compileStatement(
                    "UPDATE attendance_record SET status=?, source=?, check_time=?, updated_at=?, manual_lock=1 "
                            + "WHERE _id=?");
            try {
                stmt.bindString(1, status.code);
                stmt.bindString(2, Source.MANUAL.code);
                if (checkTime == null) {
                    stmt.bindNull(3);
                } else {
                    stmt.bindLong(3, checkTime);
                }
                stmt.bindLong(4, now);
                stmt.bindLong(5, record.id);
                int rows = stmt.executeUpdateDelete();
                if (rows != 1) {
                    throw new IllegalStateException("考勤记录更新失败");
                }
            } finally {
                stmt.close();
            }
            insertAudit(db, record.id, record.status.code, status.code,
                    record.source.code, Source.MANUAL.code, now, "manual");
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    @Override
    public synchronized void unlockRecord(long sessionId, long studentId, long now) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            requireOngoing(db, sessionId, "场次已结束，不能解除锁定");
            AttendanceRecord record = findRecordById(db, sessionId, studentId);
            if (record == null) {
                throw new IllegalArgumentException("考勤记录不存在");
            }
            Source newSource = record.source;
            if (record.status == Status.ABSENT && record.source == Source.MANUAL) {
                newSource = Source.NONE;
            }
            SQLiteStatement stmt = db.compileStatement(
                    "UPDATE attendance_record SET source=?, updated_at=?, manual_lock=0 WHERE _id=?");
            try {
                stmt.bindString(1, newSource.code);
                stmt.bindLong(2, now);
                stmt.bindLong(3, record.id);
                int rows = stmt.executeUpdateDelete();
                if (rows != 1) {
                    throw new IllegalStateException("考勤记录更新失败");
                }
            } finally {
                stmt.close();
            }
            insertAudit(db, record.id, record.status.code, record.status.code,
                    record.source.code, newSource.code, now, "unlock");
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    @Override
    public synchronized List<AttendanceRecord> listRecords(long sessionId) {
        SQLiteDatabase db = helper.getReadableDatabase();
        List<AttendanceRecord> out = new ArrayList<>();
        try (Cursor c = db.rawQuery(
                "SELECT _id, session_id, student_id, stu_no_snapshot, name_snapshot, status, source, "
                        + "check_time, updated_at, manual_lock FROM attendance_record "
                        + "WHERE session_id=? ORDER BY stu_no_snapshot COLLATE NOCASE, _id ASC",
                new String[]{String.valueOf(sessionId)})) {
            while (c.moveToNext()) {
                out.add(readRecord(c));
            }
        }
        return out;
    }

    @Override
    public synchronized SessionStat getSessionStat(long sessionId) {
        SQLiteDatabase db = helper.getReadableDatabase();
        int present = 0;
        int late = 0;
        int leave = 0;
        int absent = 0;
        try (Cursor c = db.rawQuery(
                "SELECT status, COUNT(*) AS cnt FROM attendance_record WHERE session_id=? GROUP BY status",
                new String[]{String.valueOf(sessionId)})) {
            while (c.moveToNext()) {
                String status = c.getString(0);
                int count = c.getInt(1);
                if (Status.PRESENT.code.equals(status)) {
                    present = count;
                } else if (Status.LATE.code.equals(status)) {
                    late = count;
                } else if (Status.LEAVE.code.equals(status)) {
                    leave = count;
                } else if (Status.ABSENT.code.equals(status)) {
                    absent = count;
                }
            }
        }
        return SessionPolicy.buildStat(present, late, leave, absent);
    }

    @Override
    public synchronized List<StudentStat> getCourseStudentStats(long courseId) {
        SQLiteDatabase db = helper.getReadableDatabase();
        List<StudentStat> out = new ArrayList<>();
        String sql = "SELECT r.student_id AS student_id, "
                + "COALESCE(s.stu_no, r.stu_no_snapshot) AS stu_no, "
                + "COALESCE(s.name, r.name_snapshot) AS student_name, "
                + "COUNT(*) AS total, "
                + "SUM(CASE WHEN r.status='present' THEN 1 ELSE 0 END) AS present_count, "
                + "SUM(CASE WHEN r.status='late' THEN 1 ELSE 0 END) AS late_count, "
                + "SUM(CASE WHEN r.status='leave' THEN 1 ELSE 0 END) AS leave_count, "
                + "SUM(CASE WHEN r.status='absent' THEN 1 ELSE 0 END) AS absent_count "
                + "FROM attendance_record r "
                + "JOIN attendance_session se ON se._id = r.session_id "
                + "LEFT JOIN student s ON s._id = r.student_id "
                + "WHERE se.course_id=? AND se.status='ended' AND se.is_demo=0 "
                + "GROUP BY r.student_id ORDER BY stu_no COLLATE NOCASE";
        try (Cursor c = db.rawQuery(sql, new String[]{String.valueOf(courseId)})) {
            while (c.moveToNext()) {
                out.add(new StudentStat(
                        c.getLong(0), c.getString(1), c.getString(2),
                        c.getInt(3), c.getInt(4), c.getInt(5), c.getInt(6), c.getInt(7)));
            }
        }
        return out;
    }

    public synchronized List<SessionExportRow> getSessionExportRows(long sessionId) {
        SQLiteDatabase db = helper.getReadableDatabase();
        AttendanceSession session = getSession(sessionId);
        if (session == null) {
            return new ArrayList<>();
        }
        String sessionLabel = "#" + session.id + " " + TimeFmt.formatSessionTime(session.startTime);
        List<SessionExportRow> out = new ArrayList<>();
        try (Cursor c = db.rawQuery(
                "SELECT stu_no_snapshot, name_snapshot, status, check_time, source "
                        + "FROM attendance_record WHERE session_id=? "
                        + "ORDER BY stu_no_snapshot COLLATE NOCASE, _id ASC",
                new String[]{String.valueOf(sessionId)})) {
            while (c.moveToNext()) {
                long checkTime = c.isNull(3) ? 0L : c.getLong(3);
                out.add(new SessionExportRow(
                        sessionLabel, session.courseName, c.getString(0), c.getString(1),
                        c.getString(2), checkTime, c.getString(4)));
            }
        }
        return out;
    }

    public synchronized void close() {
        helper.close();
    }

    // ---------------------------------------------------------------- 内部工具

    private static String sessionSelectSql() {
        return "SELECT s._id, s.course_id, s.start_time, s.late_after, s.end_time, s.status, s.mode, "
                + "s.is_demo, COALESCE(c.name,'') AS course_name, COALESCE(c.class_name,'') AS class_name "
                + "FROM attendance_session s LEFT JOIN course c ON c._id=s.course_id";
    }

    private static void requireOngoing(SQLiteDatabase db, long sessionId, String message) {
        try (Cursor c = db.rawQuery("SELECT status FROM attendance_session WHERE _id=?",
                new String[]{String.valueOf(sessionId)})) {
            if (!c.moveToFirst() || !SessionStatus.ONGOING.code.equals(c.getString(0))) {
                throw new IllegalStateException(message);
            }
        }
    }

    private static AttendanceRecord findRecord(SQLiteDatabase db, long sessionId, String stuNo) {
        try (Cursor c = db.rawQuery(
                "SELECT _id, session_id, student_id, stu_no_snapshot, name_snapshot, status, source, "
                        + "check_time, updated_at, manual_lock FROM attendance_record "
                        + "WHERE session_id=? AND stu_no_snapshot=? LIMIT 1",
                new String[]{String.valueOf(sessionId), stuNo})) {
            return c.moveToFirst() ? readRecord(c) : null;
        }
    }

    private static AttendanceRecord findRecordById(SQLiteDatabase db, long sessionId, long studentId) {
        try (Cursor c = db.rawQuery(
                "SELECT _id, session_id, student_id, stu_no_snapshot, name_snapshot, status, source, "
                        + "check_time, updated_at, manual_lock FROM attendance_record "
                        + "WHERE session_id=? AND student_id=? LIMIT 1",
                new String[]{String.valueOf(sessionId), String.valueOf(studentId)})) {
            return c.moveToFirst() ? readRecord(c) : null;
        }
    }

    private static void insertAudit(SQLiteDatabase db, long recordId, String oldStatus, String newStatus,
                                    String oldSource, String newSource, long changedAt, String reason) {
        ContentValues cv = new ContentValues();
        cv.put("record_id", recordId);
        cv.put("old_status", oldStatus);
        cv.put("new_status", newStatus);
        cv.put("old_source", oldSource);
        cv.put("new_source", newSource);
        cv.put("changed_at", changedAt);
        cv.put("reason", reason);
        db.insertOrThrow("attendance_audit", null, cv);
    }

    private static Long findStudentIdByStuNo(SQLiteDatabase db, String stuNo) {
        try (Cursor c = db.rawQuery("SELECT _id FROM student WHERE stu_no=?",
                new String[]{stuNo})) {
            return c.moveToFirst() ? c.getLong(0) : null;
        }
    }

    private static void linkCourseStudent(SQLiteDatabase db, long courseId, long studentId) {
        try (Cursor c = db.rawQuery(
                "SELECT active FROM course_student WHERE course_id=? AND student_id=?",
                new String[]{String.valueOf(courseId), String.valueOf(studentId)})) {
            if (c.moveToFirst()) {
                if (c.getInt(0) != 1) {
                    ContentValues cv = new ContentValues();
                    cv.put("active", 1);
                    db.update("course_student", cv, "course_id=? AND student_id=?",
                            new String[]{String.valueOf(courseId), String.valueOf(studentId)});
                }
                return;
            }
        }
        ContentValues cv = new ContentValues();
        cv.put("course_id", courseId);
        cv.put("student_id", studentId);
        cv.put("active", 1);
        db.insertOrThrow("course_student", null, cv);
    }

    private static Student readStudent(Cursor c) {
        return new Student(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3) == 1);
    }

    private static Course readCourse(Cursor c) {
        return new Course(c.getLong(0), c.getString(1), c.getString(2), c.getString(3),
                c.getString(4), c.getInt(5) == 1);
    }

    private static AttendanceSession readSession(Cursor c) {
        long endTime = c.isNull(4) ? 0L : c.getLong(4);
        return new AttendanceSession(
                c.getLong(0), c.getLong(1), c.getString(8), c.getString(9),
                c.getLong(2), c.getLong(3), endTime,
                SessionStatus.fromCode(c.getString(5)), SessionMode.fromCode(c.getString(6)),
                c.getInt(7) == 1);
    }

    private static AttendanceRecord readRecord(Cursor c) {
        long checkTime = c.isNull(7) ? 0L : c.getLong(7);
        return new AttendanceRecord(
                c.getLong(0), c.getLong(1), c.getLong(2), c.getString(3), c.getString(4),
                Status.fromCode(c.getString(5)), Source.fromCode(c.getString(6)),
                checkTime, c.getLong(8), c.getInt(9) == 1);
    }

    private static String requireText(String value, String message) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static final class MemberSnapshot {
        final long id;
        final String stuNo;
        final String name;

        MemberSnapshot(long id, String stuNo, String name) {
            this.id = id;
            this.stuNo = stuNo;
            this.name = name;
        }
    }
}