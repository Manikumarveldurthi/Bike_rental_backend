package com.business.bikerental.finance;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Minimal one-page A4 PDF writer with no third-party dependency (built-in Helvetica / Helvetica-Bold only).
 * Coordinates are millimetres measured from the TOP-LEFT of the page, like the browser invoice (jsPDF).
 * Characters outside Latin-1 (e.g. Telugu or Hindi names) cannot be drawn with the built-in fonts and print as "?".
 */
public final class SimplePdf {
    public enum Align { LEFT, RIGHT }

    private static final double PT_PER_MM = 72.0 / 25.4;
    private static final double PAGE_W_MM = 210.0, PAGE_H_MM = 297.0;

    /** Helvetica advance widths (1/1000 em) for ASCII 32..126. */
    private static final int[] REGULAR = {
            278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
            556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
            1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,
            667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
            333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556,
            556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584};
    /** Helvetica-Bold advance widths for ASCII 32..126. */
    private static final int[] BOLD = {
            278, 333, 474, 556, 556, 889, 722, 238, 333, 333, 389, 584, 278, 333, 278, 278,
            556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 333, 333, 584, 584, 584, 611,
            975, 722, 722, 722, 722, 667, 611, 778, 722, 278, 556, 722, 611, 833, 722, 778,
            667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 333, 278, 333, 584, 556,
            333, 556, 611, 556, 611, 556, 333, 611, 611, 278, 278, 556, 278, 889, 611, 611,
            611, 611, 389, 556, 333, 611, 556, 778, 556, 556, 500, 389, 280, 389, 584};

    private final StringBuilder content = new StringBuilder();

    /** Width of a string in millimetres. */
    public double width(String s, double sizePt, boolean bold) {
        int units = 0;
        for (char c : latin1(s).toCharArray()) units += advance(c, bold);
        return units / 1000.0 * sizePt / PT_PER_MM;
    }

    public void text(String s, double xMm, double yMm, double sizePt, boolean bold, Align align, double gray) {
        String t = latin1(s);
        double x = align == Align.RIGHT ? xMm - width(t, sizePt, bold) : xMm;
        content.append(String.format(Locale.ROOT, "%.3f g BT /%s %.2f Tf %.2f %.2f Td (%s) Tj ET\n",
                gray, bold ? "F2" : "F1", sizePt, x * PT_PER_MM, (PAGE_H_MM - yMm) * PT_PER_MM, escape(t)));
    }

    public void line(double x1, double y1, double x2, double y2, double gray) {
        content.append(String.format(Locale.ROOT, "%.3f G 0.6 w %.2f %.2f m %.2f %.2f l S\n",
                gray, x1 * PT_PER_MM, (PAGE_H_MM - y1) * PT_PER_MM, x2 * PT_PER_MM, (PAGE_H_MM - y2) * PT_PER_MM));
    }

    /** Greedy word wrap to a maximum width in mm; a single over-long word is hard-cut so nothing runs off the page. */
    public List<String> wrap(String s, double maxMm, double sizePt, boolean bold) {
        List<String> out = new ArrayList<>();
        String cur = "";
        for (String word : latin1(s == null ? "" : s).trim().split("\\s+")) {
            if (word.isEmpty()) continue;
            while (width(word, sizePt, bold) > maxMm && word.length() > 1) {      // hard-cut very long tokens
                int cut = word.length();
                while (cut > 1 && width(word.substring(0, cut), sizePt, bold) > maxMm) cut--;
                if (!cur.isEmpty()) { out.add(cur); cur = ""; }
                out.add(word.substring(0, cut));
                word = word.substring(cut);
            }
            String next = cur.isEmpty() ? word : cur + " " + word;
            if (!cur.isEmpty() && width(next, sizePt, bold) > maxMm) { out.add(cur); cur = word; } else cur = next;
        }
        if (!cur.isEmpty()) out.add(cur);
        return out;
    }

    public byte[] build() {
        byte[] stream = content.toString().getBytes(StandardCharsets.ISO_8859_1);
        List<byte[]> objects = new ArrayList<>();
        objects.add(ascii("<< /Type /Catalog /Pages 2 0 R >>"));
        objects.add(ascii("<< /Type /Pages /Kids [3 0 R] /Count 1 >>"));
        objects.add(ascii(String.format(Locale.ROOT,
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 %.2f %.2f] /Resources << /Font << /F1 4 0 R /F2 5 0 R >> >> /Contents 6 0 R >>",
                PAGE_W_MM * PT_PER_MM, PAGE_H_MM * PT_PER_MM)));
        objects.add(ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>"));
        objects.add(ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>"));
        ByteArrayOutputStream contentObj = new ByteArrayOutputStream();
        write(contentObj, "<< /Length " + stream.length + " >>\nstream\n");
        contentObj.writeBytes(stream);
        write(contentObj, "endstream");
        objects.add(contentObj.toByteArray());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(out, "%PDF-1.4\n");
        out.writeBytes(new byte[]{'%', (byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'});
        int[] offsets = new int[objects.size()];
        for (int i = 0; i < objects.size(); i++) {
            offsets[i] = out.size();
            write(out, (i + 1) + " 0 obj\n");
            out.writeBytes(objects.get(i));
            write(out, "\nendobj\n");
        }
        int xref = out.size();
        write(out, "xref\n0 " + (objects.size() + 1) + "\n0000000000 65535 f \n");
        for (int off : offsets) write(out, String.format(Locale.ROOT, "%010d 00000 n \n", off));
        write(out, "trailer\n<< /Size " + (objects.size() + 1) + " /Root 1 0 R >>\nstartxref\n" + xref + "\n%%EOF\n");
        return out.toByteArray();
    }

    // ---- helpers -------------------------------------------------------------------------------------------

    private static int advance(char c, boolean bold) {
        int[] table = bold ? BOLD : REGULAR;
        return c >= 32 && c <= 126 ? table[c - 32] : 556;
    }

    /** Maps text to what WinAnsiEncoding can show: Latin-1 as is, a few typographic marks, everything else "?". */
    static String latin1(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\u2013' -> sb.append((char) 0x96);   // en dash
                case '\u2014' -> sb.append((char) 0x97);   // em dash
                case '\u2018' -> sb.append((char) 0x91);
                case '\u2019' -> sb.append((char) 0x92);
                case '\u201C' -> sb.append((char) 0x93);
                case '\u201D' -> sb.append((char) 0x94);
                case '\u2022' -> sb.append((char) 0x95);   // bullet
                case '\u20AC' -> sb.append((char) 0x80);   // euro
                default -> {
                    if (c == '\n' || c == '\r' || c == '\t') sb.append(' ');
                    else if (Character.isLowSurrogate(c)) { /* second half of an emoji: already counted */ }
                    else if (c < 32 || c == 127 || c > 255) sb.append('?');
                    else sb.append(c);                       // Latin-1 and the 0x80-0x9F WinAnsi marks mapped above: safe to pass again
                }
            }
        }
        return sb.toString();
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)");
    }

    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.ISO_8859_1); }

    private static void write(ByteArrayOutputStream out, String s) { out.writeBytes(ascii(s)); }
}
