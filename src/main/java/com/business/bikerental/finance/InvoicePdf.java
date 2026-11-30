package com.business.bikerental.finance;

import com.business.bikerental.finance.InvoiceService.Invoice;
import com.business.bikerental.finance.SimplePdf.Align;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Server-side invoice PDF, laid out like the one the customer can download in the browser (frontend/src/utils/invoice.js),
 * so the copy attached to an email / WhatsApp message looks the same. All numbers come from the stored booking.
 * Built-in fonts have no rupee sign, so amounts are written "Rs. 1,500.00".
 */
public final class InvoicePdf {
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH);
    private static final double L = 18, R = 192;

    private InvoicePdf() {}

    public static byte[] render(Invoice inv, ZoneId zone) {
        SimplePdf pdf = new SimplePdf();
        double y = 22;
        pdf.text("INVOICE", L, y, 20, true, Align.LEFT, 0);
        pdf.text(orDefault(inv.business().legalName(), "Bike rental"), R, y, 11, true, Align.RIGHT, 0);

        List<String> biz = new ArrayList<>();
        addWrapped(pdf, biz, inv.business().address(), 9);
        if (has(inv.business().gstin())) biz.add("GSTIN: " + inv.business().gstin());
        if (has(inv.business().phone())) biz.add(inv.business().phone());
        if (has(inv.business().email())) biz.add(inv.business().email());
        for (int i = 0; i < biz.size(); i++) pdf.text(biz.get(i), R, y + 6 + i * 4.5, 9, false, Align.RIGHT, 0);

        y += 10;
        pdf.text("Invoice no: " + inv.invoiceNumber(), L, y, 10, false, Align.LEFT, 0);
        pdf.text("Date: " + when(inv.issuedAt(), zone), L, y + 5.5, 10, false, Align.LEFT, 0);
        y = Math.max(y + 16, 22 + 6 + biz.size() * 4.5 + 6);

        pdf.text("Billed to", L, y, 10, true, Align.LEFT, 0);
        pdf.text(inv.customerName(), L, y + 5.5, 10, false, Align.LEFT, 0);
        pdf.text(inv.customerPhone(), L, y + 11, 10, false, Align.LEFT, 0);
        pdf.text(inv.customerEmail(), L, y + 16.5, 10, false, Align.LEFT, 0);

        pdf.text("Rental", 110, y, 10, true, Align.LEFT, 0);
        pdf.text(inv.bikeName(), 110, y + 5.5, 10, false, Align.LEFT, 0);
        pdf.text("Pickup: " + when(inv.pickup(), zone), 110, y + 11, 10, false, Align.LEFT, 0);
        pdf.text("Return: " + when(inv.returnAt(), zone), 110, y + 16.5, 10, false, Align.LEFT, 0);
        if (inv.deliveryRequested() && has(inv.deliveryAddress())) {
            List<String> addr = pdf.wrap("Delivery: " + inv.deliveryAddress(), R - 110, 10, false);
            for (int i = 0; i < Math.min(3, addr.size()); i++) pdf.text(addr.get(i), 110, y + 22 + i * 4.5, 10, false, Align.LEFT, 0);
        }
        y += 34;
        pdf.line(L, y, R, y, 0.78);
        y += 7;

        for (String[] row : moneyLines(inv)) {
            pdf.text(row[0], L, y, 10, false, Align.LEFT, 0);
            pdf.text(row[1], R, y, 10, false, Align.RIGHT, 0);
            y += 7;
        }
        pdf.line(L, y - 3, R, y - 3, 0.78);
        y += 3;
        pdf.text("Total", L, y, 10, true, Align.LEFT, 0);
        pdf.text(rs(inv.total()), R, y, 10, true, Align.RIGHT, 0);
        y += 7;
        pdf.text("Paid online", L, y, 10, false, Align.LEFT, 0);
        pdf.text(rs(inv.paidOnline()), R, y, 10, false, Align.RIGHT, 0);
        y += 7;
        pdf.text("Balance due", L, y, 10, true, Align.LEFT, 0);
        pdf.text(rs(inv.balanceDue()), R, y, 10, true, Align.RIGHT, 0);

        pdf.text("This is a computer-generated invoice for your bike rental booking.", L, 280, 8, false, Align.LEFT, 0.47);
        return pdf.build();
    }

    /** The money lines in order. Zero lines the customer was never charged are left out (same rule as the browser invoice). */
    static List<String[]> moneyLines(Invoice inv) {
        List<String[]> lines = new ArrayList<>();
        lines.add(new String[]{"Bike rental (" + inv.billedDays() + " day" + (inv.billedDays() > 1 ? "s" : "") + ")", rs(inv.rental())});
        if (nonZero(inv.delivery())) lines.add(new String[]{"Delivery", rs(inv.delivery())});
        if (nonZero(inv.discount())) lines.add(new String[]{"Discount", "- " + rs(inv.discount())});
        if (nonZero(inv.tax())) lines.add(new String[]{"Tax", rs(inv.tax())});
        if (nonZero(inv.deposit())) lines.add(new String[]{"Refundable security deposit", rs(inv.deposit())});
        return lines;
    }

    /** "Rs. 1,57,882.50": Indian digit grouping, written by hand so it never depends on the JVM's locale data. */
    static String rs(BigDecimal n) {
        BigDecimal v = (n == null ? BigDecimal.ZERO : n).setScale(2, java.math.RoundingMode.HALF_UP);
        String plain = v.abs().toPlainString();
        String whole = plain.substring(0, plain.indexOf('.')), frac = plain.substring(plain.indexOf('.'));
        StringBuilder g = new StringBuilder();
        int len = whole.length();
        if (len <= 3) g.append(whole);
        else {
            String head = whole.substring(0, len - 3);
            for (int i = 0; i < head.length(); i++) {
                if (i > 0 && (head.length() - i) % 2 == 0) g.append(',');
                g.append(head.charAt(i));
            }
            g.append(',').append(whole.substring(len - 3));
        }
        return "Rs. " + (v.signum() < 0 ? "-" : "") + g + frac;
    }

    private static String when(Instant t, ZoneId zone) { return t == null ? "-" : WHEN.format(t.atZone(zone)); }
    private static boolean nonZero(BigDecimal n) { return n != null && n.signum() != 0; }
    private static boolean has(String s) { return s != null && !s.isBlank(); }
    private static String orDefault(String s, String d) { return has(s) ? s : d; }

    private static void addWrapped(SimplePdf pdf, List<String> into, String text, double size) {
        if (has(text)) into.addAll(pdf.wrap(text, 80, size, false));
    }
}
