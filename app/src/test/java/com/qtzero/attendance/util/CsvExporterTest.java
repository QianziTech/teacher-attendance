package com.qtzero.attendance.util;

import com.qtzero.attendance.data.model.SessionExportRow;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CsvExporterTest {
    @Test
    public void headerOnlyWhenEmpty() throws Exception {
        String csv = CsvExporter.toCsv(Collections.emptyList());
        assertEquals("场次,课程,学号,姓名,状态,签到时间,来源\n", csv);
        assertEquals("场次,课程,学号,姓名,状态,签到时间,来源\n", CsvExporter.toCsv(null));
        byte[] bytes = CsvExporter.toUtf8BomBytes(null);
        assertEquals((byte) 0xEF, bytes[0]);
        assertEquals((byte) 0xBB, bytes[1]);
        assertEquals((byte) 0xBF, bytes[2]);
        assertEquals("场次,课程,学号,姓名,状态,签到时间,来源\n",
                new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8));
    }

    @Test
    public void rowsAreEscapedAndContainExpectedColumns() {
        List<SessionExportRow> rows = new ArrayList<>();
        rows.add(new SessionExportRow("第1场 2026-12-22 08:00", "软件测试", "2023001", "张三",
                "present", 1_700_000_000_000L, "web"));
        rows.add(new SessionExportRow("第2场", "软件,测试", "2023002", "李\"四\"",
                "leave", 0L, "manual"));
        rows.add(new SessionExportRow("第3场", "课程", "2023003", "王五",
                "absent", 0L, "none"));
        String csv = CsvExporter.toCsv(rows);
        String[] lines = csv.split("\n");
        assertEquals(4, lines.length);
        assertEquals("场次,课程,学号,姓名,状态,签到时间,来源", lines[0]);
        assertTrue(lines[1].startsWith("第1场 2026-12-22 08:00,软件测试,2023001,张三,present,"));
        assertTrue(lines[1].endsWith(",web"));
        assertEquals("第2场,\"软件,测试\",2023002,\"李\"\"四\"\"\",leave,,manual", lines[2]);
        assertEquals("第3场,课程,2023003,王五,absent,,none", lines[3]);
        assertFalse(lines[1].startsWith("\uFEFF"));
    }

    @Test
    public void formulaInjectionIsNeutralized() {
        assertEquals("'=cmd()", CsvExporter.escapeCell("=cmd()"));
        assertEquals("'+1", CsvExporter.escapeCell("+1"));
        assertEquals("'-1", CsvExporter.escapeCell("-1"));
        assertEquals("'@sum", CsvExporter.escapeCell("@sum"));
        assertEquals("'\tTAB", CsvExporter.escapeCell("\tTAB"));
        assertEquals("\"'\rCR\"", CsvExporter.escapeCell("\rCR"));
        assertEquals("normal", CsvExporter.escapeCell("normal"));
        assertEquals("", CsvExporter.escapeCell(null));
        assertEquals("\"'=a,b\"", CsvExporter.escapeCell("=a,b"));
    }

    @Test
    public void writeMatchesToUtf8BomBytes() throws Exception {
        List<SessionExportRow> rows = Arrays.asList(
                new SessionExportRow("第1场", "软件测试", "2023001", "张三", "late", 1_700_000_000_000L, "ble"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        CsvExporter.write(out, rows);
        assertArrayEquals(CsvExporter.toUtf8BomBytes(rows), out.toByteArray());
    }
}