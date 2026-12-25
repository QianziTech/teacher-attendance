package com.qtzero.attendance.domain;

import com.qtzero.attendance.data.model.AttendanceRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 场次签到结果页的名单检索过滤：按状态与关键字（姓名/学号）组合过滤。
 */
public final class SessionResultFilter {
    private SessionResultFilter() {
    }

    public static boolean matches(AttendanceRecord record, Status status, String query) {
        if (record == null) {
            return false;
        }
        if (status != null && record.status != status) {
            return false;
        }
        String keyword = normalize(query);
        if (keyword.isEmpty()) {
            return true;
        }
        return contains(record.nameSnapshot, keyword) || contains(record.stuNoSnapshot, keyword);
    }

    public static List<AttendanceRecord> apply(List<AttendanceRecord> records, Status status, String query) {
        List<AttendanceRecord> out = new ArrayList<>();
        if (records == null) {
            return out;
        }
        for (AttendanceRecord record : records) {
            if (matches(record, status, query)) {
                out.add(record);
            }
        }
        return out;
    }

    public static int count(List<AttendanceRecord> records, Status status) {
        if (records == null) {
            return 0;
        }
        int count = 0;
        for (AttendanceRecord record : records) {
            if (record != null && (status == null || record.status == status)) {
                count++;
            }
        }
        return count;
    }

    private static String normalize(String query) {
        return query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean contains(String value, String keyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(keyword);
    }
}