package ge.tsu.minic.web;

import java.util.Map;

/** Just enough JSON writing for the playground, so the project needs no library. */
final class Json {

    private Json() {
    }

    /** Already-written JSON, inserted as it is. */
    record Raw(String json) {
    }

    static Raw raw(String json) {
        return new Raw(json);
    }

    /** {@code object("a", 1, "b", "x")} → {@code {"a":1,"b":"x"}} */
    static String object(Object... keysAndValues) {
        StringBuilder out = new StringBuilder("{");
        for (int i = 0; i < keysAndValues.length; i += 2) {
            if (i > 0) {
                out.append(',');
            }
            out.append(string((String) keysAndValues[i])).append(':').append(value(keysAndValues[i + 1]));
        }
        return out.append('}').toString();
    }

    static Raw map(Map<String, Integer> values) {
        StringBuilder out = new StringBuilder("{");
        values.forEach((key, value) -> {
            if (out.length() > 1) {
                out.append(',');
            }
            out.append(string(key)).append(':').append(value);
        });
        return raw(out.append('}').toString());
    }

    private static String value(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Raw r) {
            return r.json();
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        return string(value.toString());
    }

    static String string(String s) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
