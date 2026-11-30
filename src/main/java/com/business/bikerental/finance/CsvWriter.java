package com.business.bikerental.finance;

import java.math.BigDecimal;

/**
 * Minimal RFC 4180 CSV writer with spreadsheet-injection protection.
 * Text cells that start with = + - @ (or tab/CR) would be executed as formulas by Excel/Sheets, so they are prefixed with an
 * apostrophe. Numbers are written as numbers (a negative amount must stay numeric). Output should start with BOM so Excel reads UTF-8.
 */
public final class CsvWriter {
    public static final String BOM = "\uFEFF";

    private CsvWriter() {}

    public static String cell(Object v) {
        if (v == null) return "";
        String s = v instanceof BigDecimal d ? d.toPlainString() : String.valueOf(v);
        if (!(v instanceof Number) && !s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            s = '"' + s.replace("\"", "\"\"") + '"';
        }
        return s;
    }

    public static String row(Object... cells) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(cell(cells[i]));
        }
        return sb.append("\r\n").toString();
    }
}
