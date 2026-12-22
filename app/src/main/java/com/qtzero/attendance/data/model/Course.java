package com.qtzero.attendance.data.model;

public final class Course {
    public final long id;
    public final String name;
    public final String className;
    public final String room;
    public final String time;
    public final boolean active;

    public Course(long id, String name, String className, String room, String time, boolean active) {
        this.id = id;
        this.name = name;
        this.className = className;
        this.room = room;
        this.time = time;
        this.active = active;
    }

    public String metaText() {
        StringBuilder sb = new StringBuilder();
        appendPart(sb, className);
        appendPart(sb, room);
        appendPart(sb, time);
        return sb.length() == 0 ? "未填写班级/教室/时间" : sb.toString();
    }

    private static void appendPart(StringBuilder sb, String part) {
        if (part == null || part.trim().isEmpty()) {
            return;
        }
        if (sb.length() > 0) {
            sb.append(" · ");
        }
        sb.append(part.trim());
    }
}