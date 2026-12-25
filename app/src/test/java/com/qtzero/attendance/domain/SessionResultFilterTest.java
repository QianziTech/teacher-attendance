package com.qtzero.attendance.domain;

import com.qtzero.attendance.data.model.AttendanceRecord;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SessionResultFilterTest {
    private static final long NOW = 1_700_000_000_000L;

    private static AttendanceRecord record(long id, String stuNo, String name, Status status) {
        return new AttendanceRecord(id, 1L, id, stuNo, name, status,
                status == Status.ABSENT ? Source.NONE : Source.WEB, NOW, NOW, false);
    }

    private static List<AttendanceRecord> sample() {
        return new ArrayList<>(Arrays.asList(
                record(1L, "2026001", "林晨", Status.PRESENT),
                record(2L, "2026002", "周雨桐", Status.LATE),
                record(3L, "2026003", "陈子昂", Status.LEAVE),
                record(4L, "2026004", "Alice", Status.ABSENT)));
    }

    @Test
    public void apply_nullRecords_returnsEmpty() {
        assertTrue(SessionResultFilter.apply(null, null, null).isEmpty());
    }

    @Test
    public void apply_noFilter_keepsAllInOriginalOrder() {
        List<AttendanceRecord> out = SessionResultFilter.apply(sample(), null, " ");
        assertEquals(4, out.size());
        assertEquals("2026001", out.get(0).stuNoSnapshot);
        assertEquals("2026004", out.get(3).stuNoSnapshot);
    }

    @Test
    public void apply_statusFilter_returnsOnlyMatchingStatus() {
        List<AttendanceRecord> out = SessionResultFilter.apply(sample(), Status.LATE, "");
        assertEquals(1, out.size());
        assertEquals("周雨桐", out.get(0).nameSnapshot);
    }

    @Test
    public void apply_query_matchesNameAndStuNoCaseInsensitively() {
        List<AttendanceRecord> byName = SessionResultFilter.apply(sample(), null, " 雨桐 ");
        assertEquals(1, byName.size());
        assertEquals("2026002", byName.get(0).stuNoSnapshot);

        List<AttendanceRecord> byNo = SessionResultFilter.apply(sample(), null, "2026003");
        assertEquals(1, byNo.size());
        assertEquals("陈子昂", byNo.get(0).nameSnapshot);

        List<AttendanceRecord> byLatin = SessionResultFilter.apply(sample(), null, "aLiCe");
        assertEquals(1, byLatin.size());
        assertEquals("2026004", byLatin.get(0).stuNoSnapshot);
    }

    @Test
    public void apply_combinesStatusAndQuery() {
        List<AttendanceRecord> out = SessionResultFilter.apply(sample(), Status.PRESENT, "林");
        assertEquals(1, out.size());
        assertTrue(SessionResultFilter.apply(sample(), Status.LATE, "林").isEmpty());
    }

    @Test
    public void apply_noMatch_returnsEmpty() {
        assertTrue(SessionResultFilter.apply(sample(), Status.ABSENT, "林晨").isEmpty());
        assertTrue(SessionResultFilter.apply(sample(), null, "不存在的学生").isEmpty());
    }

    @Test
    public void matches_handlesNullSnapshotsAndNullRecord() {
        AttendanceRecord nullFields = new AttendanceRecord(9L, 1L, 9L, null, null,
                Status.ABSENT, Source.NONE, 0L, 0L, false);
        assertFalse(SessionResultFilter.matches(null, null, ""));
        assertTrue(SessionResultFilter.matches(nullFields, null, ""));
        assertFalse(SessionResultFilter.matches(nullFields, null, "2026"));
    }

    @Test
    public void count_allAndByStatus() {
        List<AttendanceRecord> records = sample();
        assertEquals(4, SessionResultFilter.count(records, null));
        assertEquals(1, SessionResultFilter.count(records, Status.PRESENT));
        assertEquals(1, SessionResultFilter.count(records, Status.LATE));
        assertEquals(1, SessionResultFilter.count(records, Status.LEAVE));
        assertEquals(1, SessionResultFilter.count(records, Status.ABSENT));
        assertEquals(0, SessionResultFilter.count(null, null));
        assertEquals(0, SessionResultFilter.count(new ArrayList<>(), Status.PRESENT));
    }
}