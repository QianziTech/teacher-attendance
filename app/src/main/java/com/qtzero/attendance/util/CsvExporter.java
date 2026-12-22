package com.qtzero.attendance.util;

import com.qtzero.attendance.data.model.SessionExportRow;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class CsvExporter {
    private static final byte[] UTF8_BOM = new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private CsvExporter() {
    }

    public static byte[] toUtf8BomBytes(List<SessionExportRow> rows) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            out.write(UTF8_BOM);
            out.write(toCsv(rows).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    public static String toCsv(List<SessionExportRow> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append("场次,课程,学号,姓名,状态,签到时间,来源\n");
        if (rows != null) {
            for (SessionExportRow row : rows) {
                sb.append(escapeCell(row.sessionLabel)).append(',');
                sb.append(escapeCell(row.courseName)).append(',');
                sb.append(escapeCell(row.stuNo)).append(',');
                sb.append(escapeCell(row.name)).append(',');
                sb.append(escapeCell(row.statusCode)).append(',');
                sb.append(escapeCell(row.checkTime > 0L ? TimeFmt.formatDateTime(row.checkTime) : "")).append(',');
                sb.append(escapeCell(row.sourceCode)).append('\n');
            }
        }
        return sb.toString();
    }

    public static void write(OutputStream out, List<SessionExportRow> rows) throws IOException {
        out.write(toUtf8BomBytes(rows));
        out.flush();
    }

    public static String escapeCell(String value) {
        if (value == null) {
            return "";
        }
        String safe = value;
        if (!safe.isEmpty()) {
            char first = safe.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@'
                    || first == '\t' || first == '\r') {
                safe = "'" + safe;
            }
        }
        boolean needQuote = safe.indexOf(',') >= 0 || safe.indexOf('"') >= 0
                || safe.indexOf('\n') >= 0 || safe.indexOf('\r') >= 0;
        if (!needQuote) {
            return safe;
        }
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }
}