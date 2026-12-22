package com.qtzero.attendance.web;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 仅覆盖本项目需要的平坦 JSON 对象（字符串值），避免依赖 Android org.json，便于 JVM 测试。
 */
public final class MiniJson {
    private MiniJson() {
    }

    public static final class JsonException extends Exception {
        public JsonException(String message) {
            super(message);
        }
    }

    public static String quote(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(value.length() + 16);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    public static Map<String, String> parseFlatObject(String json) throws JsonException {
        if (json == null) {
            throw new JsonException("empty json");
        }
        Parser p = new Parser(json);
        Map<String, String> out = new LinkedHashMap<>();
        p.skipWs();
        p.expect('{');
        p.skipWs();
        if (p.peek() == '}') {
            p.pos++;
            p.skipWs();
            p.requireEnd();
            return out;
        }
        while (true) {
            p.skipWs();
            String key = p.readString();
            p.skipWs();
            p.expect(':');
            p.skipWs();
            if (p.peek() != '"') {
                throw new JsonException("only string values are accepted");
            }
            String value = p.readString();
            if (out.containsKey(key)) {
                throw new JsonException("duplicate key");
            }
            out.put(key, value);
            p.skipWs();
            char c = p.next();
            if (c == '}') {
                break;
            }
            if (c != ',') {
                throw new JsonException("expected , or }");
            }
        }
        p.skipWs();
        p.requireEnd();
        return out;
    }

    private static final class Parser {
        private final String s;
        private int pos;

        Parser(String s) {
            this.s = s;
        }

        void skipWs() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        char peek() throws JsonException {
            if (pos >= s.length()) {
                throw new JsonException("unexpected end");
            }
            return s.charAt(pos);
        }

        char next() throws JsonException {
            if (pos >= s.length()) {
                throw new JsonException("unexpected end");
            }
            return s.charAt(pos++);
        }

        void expect(char expected) throws JsonException {
            char c = next();
            if (c != expected) {
                throw new JsonException("expected " + expected);
            }
        }

        String readString() throws JsonException {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (true) {
                char c = next();
                if (c == '"') {
                    return sb.toString();
                }
                if (c < 0x20) {
                    throw new JsonException("control char in string");
                }
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                char esc = next();
                switch (esc) {
                    case '"':
                    case '\\':
                    case '/':
                        sb.append(esc);
                        break;
                    case 'b':
                        sb.append('\b');
                        break;
                    case 'f':
                        sb.append('\f');
                        break;
                    case 'n':
                        sb.append('\n');
                        break;
                    case 'r':
                        sb.append('\r');
                        break;
                    case 't':
                        sb.append('\t');
                        break;
                    case 'u':
                        if (pos + 4 > s.length()) {
                            throw new JsonException("bad unicode escape");
                        }
                        String hex = s.substring(pos, pos + 4);
                        pos += 4;
                        try {
                            sb.append((char) Integer.parseInt(hex, 16));
                        } catch (NumberFormatException e) {
                            throw new JsonException("bad unicode escape");
                        }
                        break;
                    default:
                        throw new JsonException("bad escape");
                }
            }
        }

        void requireEnd() throws JsonException {
            if (pos != s.length()) {
                throw new JsonException("trailing content");
            }
        }
    }
}