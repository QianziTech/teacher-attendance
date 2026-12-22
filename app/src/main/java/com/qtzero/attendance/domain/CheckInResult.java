package com.qtzero.attendance.domain;

public final class CheckInResult {
    public final ResultCode code;
    public final Status status;
    public final String message;

    public CheckInResult(ResultCode code, Status status, String message) {
        this.code = code;
        this.status = status;
        this.message = message;
    }

    public boolean ok() {
        return code != null && code.isSuccess();
    }

    public static CheckInResult of(ResultCode code, Status status) {
        return new CheckInResult(code, status, messageFor(code));
    }

    public static CheckInResult error(ResultCode code) {
        return new CheckInResult(code, null, messageFor(code));
    }

    public static String messageFor(ResultCode code) {
        if (code == null) {
            return "签到服务暂时不可用，请稍后重试";
        }
        switch (code) {
            case OK_PRESENT:
                return "签到成功";
            case OK_LATE:
                return "签到成功（迟到）";
            case ALREADY_CHECKED_IN:
                return "您已完成签到，无需重复提交";
            case NEEDS_TEACHER:
                return "该学生状态需由教师处理，请联系教师";
            case INVALID_TOKEN:
            case ENTRY_CLOSED:
            case SESSION_CLOSED:
                return "当前签到入口已关闭或已过期";
            case INVALID_CODE:
            case NOT_IN_ROSTER:
                return "签到码或学号不匹配，请核对后重试";
            case RATE_LIMITED:
                return "提交过于频繁，请稍后重试";
            case BAD_REQUEST:
                return "请求格式不正确";
            case DB_ERROR:
            default:
                return "签到服务暂时不可用，请稍后重试";
        }
    }
}