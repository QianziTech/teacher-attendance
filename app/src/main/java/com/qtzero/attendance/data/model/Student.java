package com.qtzero.attendance.data.model;

public final class Student {
    public final long id;
    public final String stuNo;
    public final String name;
    public final boolean active;

    public Student(long id, String stuNo, String name, boolean active) {
        this.id = id;
        this.stuNo = stuNo;
        this.name = name;
        this.active = active;
    }
}