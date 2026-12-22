package com.qtzero.attendance.web;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MiniJsonTest {
    @Test
    public void parsesFlatStringObject() throws Exception {
        Map<String, String> m = MiniJson.parseFlatObject(
                " { \"token\" : \"abc\", \"note\" : \"line\\nquote\\\"slash\\\\unicode\\u4e2d\" } ");
        assertEquals(2, m.size());
        assertEquals("abc", m.get("token"));
        assertEquals("line\nquote\"slash\\unicode中", m.get("note"));
    }

    @Test
    public void parsesEscapesAndEmptyObject() throws Exception {
        assertEquals(0, MiniJson.parseFlatObject("{}").size());
        Map<String, String> m = MiniJson.parseFlatObject(
                "{\"a\":\"\\b\\f\\r\\t\\/\\u0041\"}");
        assertEquals("\b\f\r\t/A", m.get("a"));
    }

    @Test
    public void quoteRoundTrip() throws Exception {
        String raw = "中文\"\\\n\r\t\b\f\u0001/";
        String json = "{\"v\":" + MiniJson.quote(raw) + "}";
        assertEquals(raw, MiniJson.parseFlatObject(json).get("v"));
        assertEquals("null", MiniJson.quote(null));
    }

    @Test
    public void rejectsInvalidInputs() {
        String[] bad = {
                null,
                "",
                "[]",
                "{",
                "{\"a\":1}",
                "{\"a\":true}",
                "{\"a\":null}",
                "{\"a\":\"b\",}",
                "{\"a\":\"b\"} trailing",
                "{\"a\":\"b\",\"a\":\"c\"}",
                "{\"a\":\"\\x\"}",
                "{\"a\":\"\\u12\"}",
                "{\"a\":\"raw\nnewline\"}",
                "{\"a\":\"b\",\"c\":{}}",
        };
        for (String json : bad) {
            boolean threw = false;
            try {
                MiniJson.parseFlatObject(json);
            } catch (MiniJson.JsonException e) {
                threw = true;
            }
            assertTrue("应当拒绝: " + json, threw);
        }
    }

    @Test
    public void headerLookupIsCaseInsensitiveByContract() {
        java.util.Map<String, String> headers = new java.util.HashMap<>();
        headers.put("content-type", "application/json");
        HttpRequest req = new HttpRequest("POST", "/api/checkin", "", headers, null, null);
        assertEquals("application/json", req.header("content-type"));
        assertEquals("", req.query);
        assertEquals(0, req.body.length);
        assertEquals("", req.remoteIp);
        assertNull(req.header("missing"));
    }
}