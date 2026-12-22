package com.qtzero.attendance.data;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

public final class DbHelper extends SQLiteOpenHelper {
    public static final String DB_NAME = "attendance_v3.db";
    public static final int DB_VERSION = 3;

    public DbHelper(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        createSchema(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 3) {
            migrateToV3(db);
        }
    }

    private void createSchema(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS student ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "stu_no TEXT NOT NULL UNIQUE,"
                + "name TEXT NOT NULL,"
                + "active INTEGER NOT NULL DEFAULT 1,"
                + "device_key TEXT"
                + ")");

        db.execSQL("CREATE TABLE IF NOT EXISTS course ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "name TEXT NOT NULL,"
                + "class_name TEXT NOT NULL DEFAULT '',"
                + "room TEXT NOT NULL DEFAULT '',"
                + "time TEXT NOT NULL DEFAULT '',"
                + "active INTEGER NOT NULL DEFAULT 1"
                + ")");

        db.execSQL("CREATE TABLE IF NOT EXISTS course_student ("
                + "course_id INTEGER NOT NULL,"
                + "student_id INTEGER NOT NULL,"
                + "active INTEGER NOT NULL DEFAULT 1,"
                + "PRIMARY KEY(course_id, student_id),"
                + "FOREIGN KEY(course_id) REFERENCES course(_id) ON DELETE CASCADE,"
                + "FOREIGN KEY(student_id) REFERENCES student(_id) ON DELETE CASCADE"
                + ")");

        db.execSQL("CREATE TABLE IF NOT EXISTS attendance_session ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "course_id INTEGER NOT NULL,"
                + "start_time INTEGER NOT NULL,"
                + "late_after INTEGER NOT NULL,"
                + "end_time INTEGER,"
                + "status TEXT NOT NULL,"
                + "mode TEXT NOT NULL,"
                + "is_demo INTEGER NOT NULL DEFAULT 0,"
                + "FOREIGN KEY(course_id) REFERENCES course(_id)"
                + ")");

        db.execSQL("CREATE TABLE IF NOT EXISTS attendance_record ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "session_id INTEGER NOT NULL,"
                + "student_id INTEGER NOT NULL,"
                + "stu_no_snapshot TEXT NOT NULL,"
                + "name_snapshot TEXT NOT NULL,"
                + "status TEXT NOT NULL,"
                + "source TEXT NOT NULL,"
                + "check_time INTEGER,"
                + "updated_at INTEGER NOT NULL,"
                + "manual_lock INTEGER NOT NULL DEFAULT 0,"
                + "FOREIGN KEY(session_id) REFERENCES attendance_session(_id) ON DELETE CASCADE,"
                + "FOREIGN KEY(student_id) REFERENCES student(_id)"
                + ")");

        db.execSQL("CREATE TABLE IF NOT EXISTS attendance_audit ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "record_id INTEGER NOT NULL,"
                + "old_status TEXT,"
                + "new_status TEXT,"
                + "old_source TEXT,"
                + "new_source TEXT,"
                + "changed_at INTEGER NOT NULL,"
                + "reason TEXT,"
                + "FOREIGN KEY(record_id) REFERENCES attendance_record(_id) ON DELETE CASCADE"
                + ")");

        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_record_session_student "
                + "ON attendance_record(session_id, student_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_record_student "
                + "ON attendance_record(student_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_record_session_stuno "
                + "ON attendance_record(session_id, stu_no_snapshot)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_session_course "
                + "ON attendance_session(course_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_course_student_student "
                + "ON course_student(student_id)");
    }

    /**
     * 旧库迁移预留：补齐 V3 结构，保留历史 ID 与记录；V1 的 source=auto 映射为 ble。
     * 仓库内暂无旧版工程，完整字段映射需旧版 DDL 后继续补充测试。
     */
    private void migrateToV3(SQLiteDatabase db) {
        createSchema(db);
        if (tableExists(db, "attendance_session")) {
            ensureColumn(db, "attendance_session", "late_after", "INTEGER NOT NULL DEFAULT 0");
            ensureColumn(db, "attendance_session", "end_time", "INTEGER");
            ensureColumn(db, "attendance_session", "mode", "TEXT NOT NULL DEFAULT 'both'");
            ensureColumn(db, "attendance_session", "is_demo", "INTEGER NOT NULL DEFAULT 0");
        }
        if (tableExists(db, "attendance_record")) {
            ensureColumn(db, "attendance_record", "manual_lock", "INTEGER NOT NULL DEFAULT 0");
            ensureColumn(db, "attendance_record", "updated_at", "INTEGER NOT NULL DEFAULT 0");
            if (hasColumn(db, "attendance_record", "source")) {
                db.execSQL("UPDATE attendance_record SET source='ble' WHERE source='auto'");
            }
        }
    }

    private static boolean tableExists(SQLiteDatabase db, String table) {
        try (Cursor c = db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name=?", new String[]{table})) {
            return c.moveToFirst();
        }
    }

    private static boolean hasColumn(SQLiteDatabase db, String table, String column) {
        try (Cursor c = db.rawQuery("PRAGMA table_info(" + table + ")", null)) {
            int nameIndex = c.getColumnIndex("name");
            while (c.moveToNext()) {
                if (column.equals(c.getString(nameIndex))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void ensureColumn(SQLiteDatabase db, String table, String column, String definition) {
        if (!hasColumn(db, table, column)) {
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        }
    }
}