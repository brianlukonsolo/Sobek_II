package com.brianlukonsolo.web;

import java.io.Serial;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/// Just enough JSON for the web API, so the application keeps zero dependencies.
///
/// [#parse(String)] turns JSON text into plain Java values: `Map<String, Object>` (in
/// document order), `List<Object>`, `String`, `BigDecimal`, `Boolean` and `null`.
/// [#write(Object)] turns those values (plus any `Number` and `Iterable`) back into text.
final class Json {

    /// Deeper documents are rejected, so a hostile request cannot exhaust the stack.
    private static final int MAX_DEPTH = 64;

    private Json() {
    }

    /// Parses one JSON value that makes up the whole of `text`.
    ///
    /// @throws JsonException if `text` is not valid JSON
    static Object parse(String text) {
        Parser parser = new Parser(text);
        parser.skipWhitespace();
        Object value = parser.value(0);
        parser.skipWhitespace();
        if (!parser.atEnd()) {
            throw parser.error("unexpected text after the end of the JSON value");
        }
        return value;
    }

    /// Writes `value` as compact JSON. `NaN` and infinite numbers become `null`.
    ///
    /// @throws IllegalArgumentException if `value` holds something that has no JSON form
    static String write(Object value) {
        StringBuilder out = new StringBuilder();
        write(value, out);
        return out.toString();
    }

    private static void write(Object value, StringBuilder out) {
        switch (value) {
            case null -> out.append("null");
            case String text -> writeString(text, out);
            case Boolean flag -> out.append(flag);
            case BigDecimal number -> out.append(number.toPlainString());
            case Double number when number.isNaN() || number.isInfinite() -> out.append("null");
            case Float number when number.isNaN() || number.isInfinite() -> out.append("null");
            case Number number -> out.append(number);
            case Map<?, ?> map -> {
                out.append('{');
                boolean first = true;
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (!first) {
                        out.append(',');
                    }
                    first = false;
                    writeString(String.valueOf(entry.getKey()), out);
                    out.append(':');
                    write(entry.getValue(), out);
                }
                out.append('}');
            }
            case Iterable<?> items -> {
                out.append('[');
                boolean first = true;
                for (Object item : items) {
                    if (!first) {
                        out.append(',');
                    }
                    first = false;
                    write(item, out);
                }
                out.append(']');
            }
            default -> throw new IllegalArgumentException("no JSON form for " + value.getClass().getName());
        }
    }

    private static void writeString(String text, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20 || c == ' ' || c == ' ') {
                        out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }

    /// Thrown for text that is not valid JSON. The message says where the problem is.
    static final class JsonException extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;

        JsonException(String message) {
            super(message);
        }
    }

    /// A recursive-descent parser over one string.
    private static final class Parser {
        private final String text;
        private int position;

        Parser(String text) {
            this.text = text;
        }

        boolean atEnd() {
            return position >= text.length();
        }

        JsonException error(String message) {
            return new JsonException(message + " (at character " + (position + 1) + ")");
        }

        void skipWhitespace() {
            while (!atEnd()) {
                char c = text.charAt(position);
                if (c != ' ' && c != '\t' && c != '\n' && c != '\r') {
                    return;
                }
                position++;
            }
        }

        Object value(int depth) {
            if (depth > MAX_DEPTH) {
                throw error("JSON is nested more than " + MAX_DEPTH + " levels deep");
            }
            if (atEnd()) {
                throw error("unexpected end of JSON");
            }
            char c = text.charAt(position);
            return switch (c) {
                case '{' -> object(depth);
                case '[' -> array(depth);
                case '"' -> string();
                case 't' -> literal("true", Boolean.TRUE);
                case 'f' -> literal("false", Boolean.FALSE);
                case 'n' -> literal("null", null);
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        yield number();
                    }
                    throw error("unexpected character '" + c + "'");
                }
            };
        }

        private Map<String, Object> object(int depth) {
            Map<String, Object> map = new LinkedHashMap<>();
            position++; // {
            skipWhitespace();
            if (consume('}')) {
                return map;
            }
            while (true) {
                skipWhitespace();
                if (atEnd() || text.charAt(position) != '"') {
                    throw error("expected a quoted property name");
                }
                String key = string();
                skipWhitespace();
                expect(':');
                skipWhitespace();
                map.put(key, value(depth + 1));
                skipWhitespace();
                if (consume('}')) {
                    return map;
                }
                expect(',');
            }
        }

        private List<Object> array(int depth) {
            List<Object> list = new ArrayList<>();
            position++; // [
            skipWhitespace();
            if (consume(']')) {
                return list;
            }
            while (true) {
                skipWhitespace();
                list.add(value(depth + 1));
                skipWhitespace();
                if (consume(']')) {
                    return list;
                }
                expect(',');
            }
        }

        private String string() {
            position++; // opening quote
            StringBuilder out = new StringBuilder();
            while (true) {
                if (atEnd()) {
                    throw error("unterminated string");
                }
                char c = text.charAt(position++);
                if (c == '"') {
                    return out.toString();
                }
                if (c < 0x20) {
                    throw error("control character in string; escape it");
                }
                if (c != '\\') {
                    out.append(c);
                    continue;
                }
                if (atEnd()) {
                    throw error("unterminated escape sequence");
                }
                char escape = text.charAt(position++);
                switch (escape) {
                    case '"' -> out.append('"');
                    case '\\' -> out.append('\\');
                    case '/' -> out.append('/');
                    case 'b' -> out.append('\b');
                    case 'f' -> out.append('\f');
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    case 't' -> out.append('\t');
                    case 'u' -> out.append(unicodeEscape());
                    default -> {
                        position--;
                        throw error("invalid escape sequence \\" + escape);
                    }
                }
            }
        }

        private char unicodeEscape() {
            if (position + 4 > text.length()) {
                throw error("incomplete \\u escape");
            }
            int code = 0;
            for (int i = 0; i < 4; i++) {
                int digit = Character.digit(text.charAt(position + i), 16);
                if (digit < 0) {
                    throw error("invalid \\u escape");
                }
                code = code * 16 + digit;
            }
            position += 4;
            return (char) code;
        }

        private BigDecimal number() {
            int start = position;
            consume('-');
            if (consume('0')) {
                // a leading zero stands alone
            } else if (!digits()) {
                throw error("invalid number");
            }
            if (consume('.') && !digits()) {
                throw error("invalid number: digits expected after the decimal point");
            }
            if (consume('e') || consume('E')) {
                if (!consume('+')) {
                    consume('-');
                }
                if (!digits()) {
                    throw error("invalid number: digits expected in the exponent");
                }
            }
            try {
                return new BigDecimal(text.substring(start, position));
            } catch (NumberFormatException _) {
                throw error("invalid number");
            }
        }

        private boolean digits() {
            int start = position;
            while (!atEnd() && text.charAt(position) >= '0' && text.charAt(position) <= '9') {
                position++;
            }
            return position > start;
        }

        private Object literal(String word, Object value) {
            if (!text.startsWith(word, position)) {
                throw error("unexpected text; expected " + word);
            }
            position += word.length();
            return value;
        }

        private boolean consume(char expected) {
            if (!atEnd() && text.charAt(position) == expected) {
                position++;
                return true;
            }
            return false;
        }

        private void expect(char expected) {
            if (!consume(expected)) {
                throw error(atEnd() ? "unexpected end of JSON; expected '" + expected + "'"
                        : "expected '" + expected + "' but found '" + text.charAt(position) + "'");
            }
        }
    }
}
