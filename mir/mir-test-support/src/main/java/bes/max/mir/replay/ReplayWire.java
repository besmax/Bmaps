/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.replay;

import java.util.List;
import java.util.regex.Pattern;

final class ReplayWire {
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.-]*");
    private static final Pattern INTEGER = Pattern.compile("-?[0-9]+");
    private static final Pattern DECIMAL = Pattern.compile(
            "[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?");

    private ReplayWire() {}

    static List<Row> rows(String wire, String magic, String version) {
        var rows = wire.lines().map(line -> new Row(line.split("\t", -1))).toList();
        if (rows.size() < 2) {
            throw new IllegalArgumentException("Expected " + magic + " header and scenario");
        }
        var header = rows.getFirst().requireTag(magic).require(2);
        if (!header.field(1).equals(version)) {
            throw new IllegalArgumentException("Unsupported " + magic + " version: " + header.field(1));
        }
        return rows.subList(1, rows.size());
    }

    static void append(StringBuilder wire, String tag, Object... fields) {
        wire.append(tag);
        for (Object field : fields) {
            wire.append('\t').append(field);
        }
        wire.append('\n');
    }

    static void token(String value) {
        if (!TOKEN.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid identifier: " + value);
        }
    }

    static void text(String value) {
        if (value.isBlank() || value.codePoints().anyMatch(code -> Character.isISOControl(code)
                || (code >= Character.MIN_SURROGATE && code <= Character.MAX_SURROGATE))) {
            throw new IllegalArgumentException("Expected nonblank text without control characters");
        }
    }

    record Row(String[] fields) {
        Row requireTag(String tag) {
            if (!tag().equals(tag)) {
                throw new IllegalArgumentException("Expected " + tag + " row, got " + tag());
            }
            return this;
        }

        Row require(int count) {
            if (fields.length != count) {
                throw new IllegalArgumentException("Expected " + count + " columns in " + tag() + " row");
            }
            return this;
        }

        String tag() {
            return field(0);
        }

        String field(int index) {
            if (index >= fields.length) {
                throw new IllegalArgumentException("Missing column " + (index + 1) + " in " + tag() + " row");
            }
            return fields[index];
        }

        long integer(int index) {
            String value = field(index);
            if (!INTEGER.matcher(value).matches()) {
                throw new IllegalArgumentException("Invalid integer: " + value);
            }
            return Long.parseLong(value);
        }

        double decimal(int index) {
            String value = field(index);
            if (!DECIMAL.matcher(value).matches()) {
                throw new IllegalArgumentException("Invalid decimal: " + value);
            }
            return Double.parseDouble(value);
        }
    }
}
