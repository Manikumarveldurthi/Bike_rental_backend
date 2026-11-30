package com.business.bikerental.finance;

import static org.junit.jupiter.api.Assertions.*;

import com.business.bikerental.finance.InvoiceService.Business;
import com.business.bikerental.finance.InvoiceService.Invoice;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class InvoicePdfTest {
    private static Invoice invoice(String customer) {
        return new Invoice("INV-PRABC123", Instant.parse("2030-01-01T04:00:00Z"), "CONFIRMED",
                new Business("Pondy Rides", "12 Rue Dumas", null, "+91 90000 00000", null), customer, "9876543210", "a@b.io", "Dev Scooter",
                Instant.parse("2030-01-02T04:00:00Z"), Instant.parse("2030-01-03T04:00:00Z"), 2, false, null,
                new BigDecimal("1000"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("2000"),
                new BigDecimal("157882.5"), new BigDecimal("500"), new BigDecimal("157382.5"));
    }

    @Test
    void producesAValidSinglePagePdfWithTheStoredAmounts() {
        byte[] pdf = InvoicePdf.render(invoice("Asha"), ZoneId.of("Asia/Kolkata"));
        String raw = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(raw.startsWith("%PDF-1.4") && raw.trim().endsWith("%%EOF"));
        assertTrue(raw.contains("(INVOICE)") && raw.contains("INV-PRABC123"));
        assertTrue(raw.contains("Rs. 1,57,882.50"), "Indian digit grouping");
        assertFalse(raw.contains("(Delivery)"), "zero lines are left out");
        assertTrue(raw.contains("Refundable security deposit"));
    }

    @Test
    void indianGroupingAndOddCharactersNeverBreakTheDocument() {
        assertEquals("Rs. 0.00", InvoicePdf.rs(null));
        assertEquals("Rs. 999.00", InvoicePdf.rs(new BigDecimal("999")));
        assertEquals("Rs. 1,000.00", InvoicePdf.rs(new BigDecimal("1000")));
        assertEquals("Rs. 12,34,567.89", InvoicePdf.rs(new BigDecimal("1234567.89")));
        byte[] pdf = InvoicePdf.render(invoice("\u0C35\u0C46\u0C02\u0C15\u0C1F (A) \\ \uD83D\uDE00"), ZoneId.of("Asia/Kolkata"));
        assertTrue(pdf.length > 500);       // Telugu / emoji print as "?", parentheses and backslashes are escaped
    }
}
