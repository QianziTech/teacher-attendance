package com.qtzero.attendance.domain;

import java.util.Locale;

public final class StudentStat {
    public final long studentId;
    public final String stuNo;
    public final String name;
    public final int totalSessions;
    public final int present;
    public final int late;
    public final int leave;
    public final int absent;
    public final int actual;

    public StudentStat(long studentId, String stuNo, String name,
                       int totalSessions, int present, int late, int leave, int absent) {
        this.studentId = studentId;
        this.stuNo = stuNo;
        this.name = name;
        this.totalSessions = totalSessions;
        this.present = present;
        this.late = late;
        this.leave = leave;
        this.absent = absent;
        this.actual = present + late;
    }

    public boolean hasRate() {
        return totalSessions > 0;
    }

    public double rate() {
        return hasRate() ? actual * 100.0 / totalSessions : Double.NaN;
    }

    public String rateText() {
        return hasRate() ? String.format(Locale.US, "%.1f%%", rate()) : "—";
    }

    public String summaryText() {
        return "场次 " + totalSessions + " · 实到 " + actual + " · 迟到 " + late
                + " · 请假 " + leave + " · 未到 " + absent + " · 出勤率 " + rateText();
    }
}