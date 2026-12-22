package com.qtzero.attendance.domain;

import java.util.Locale;

public final class SessionStat {
    public final int total;
    public final int present;
    public final int late;
    public final int leave;
    public final int absent;
    public final int actual;

    public SessionStat(int present, int late, int leave, int absent) {
        this.present = present;
        this.late = late;
        this.leave = leave;
        this.absent = absent;
        this.actual = present + late;
        this.total = this.actual + leave + absent;
    }

    public boolean hasRate() {
        return total > 0;
    }

    public boolean hasLeaveExcludedRate() {
        return total - leave > 0;
    }

    public double rate() {
        return hasRate() ? actual * 100.0 / total : Double.NaN;
    }

    public double leaveExcludedRate() {
        return hasLeaveExcludedRate() ? actual * 100.0 / (total - leave) : Double.NaN;
    }

    public String rateText() {
        return hasRate() ? String.format(Locale.US, "%.1f%%", rate()) : "—";
    }

    public String leaveExcludedRateText() {
        return hasLeaveExcludedRate() ? String.format(Locale.US, "%.1f%%", leaveExcludedRate()) : "—";
    }

    public String summaryText() {
        return "应到 " + total + " · 实到 " + actual + " · 已到 " + present
                + " · 迟到 " + late + " · 请假 " + leave + " · 未到 " + absent;
    }

    public String rateSummaryText() {
        return "出勤率 " + rateText() + "（扣除请假 " + leaveExcludedRateText() + "）";
    }
}