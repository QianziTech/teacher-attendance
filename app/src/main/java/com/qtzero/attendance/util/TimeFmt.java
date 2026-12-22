package com.qtzero.attendance.util;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class TimeFmt {
    private TimeFmt() {
    }

    public static String formatDateTime(long millis) {
        if (millis <= 0L) {
            return "—";
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date(millis));
    }

    public static String formatShortDateTime(long millis) {
        if (millis <= 0L) {
            return "—";
        }
        return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(millis));
    }

    public static String formatTime(long millis) {
        if (millis <= 0L) {
            return "—";
        }
        return new SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(new Date(millis));
    }

    public static String formatSessionTime(long millis) {
        if (millis <= 0L) {
            return "—";
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date(millis));
    }
}