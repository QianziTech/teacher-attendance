package com.qtzero.attendance.data.model;

public final class SessionExportRow {
    public final String sessionLabel;
    public final String courseName;
    public final String stuNo;
    public final String name;
    public final String statusCode;
    public final long checkTime;
    public final String sourceCode;

    public SessionExportRow(String sessionLabel, String courseName, String stuNo, String name,
                            String statusCode, long checkTime, String sourceCode) {
        this.sessionLabel = sessionLabel;
        this.courseName = courseName;
        this.stuNo = stuNo;
        this.name = name;
        this.statusCode = statusCode;
        this.checkTime = checkTime;
        this.sourceCode = sourceCode;
    }
}