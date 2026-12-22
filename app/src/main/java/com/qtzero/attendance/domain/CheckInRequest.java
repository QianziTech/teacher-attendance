package com.qtzero.attendance.domain;

public final class CheckInRequest {
    public final String token;
    public final String stuNo;
    public final String code;
    public final String requestId;

    public CheckInRequest(String token, String stuNo, String code, String requestId) {
        this.token = token;
        this.stuNo = stuNo;
        this.code = code;
        this.requestId = requestId;
    }
}