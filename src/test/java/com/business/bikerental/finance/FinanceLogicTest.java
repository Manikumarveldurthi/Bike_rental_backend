package com.business.bikerental.finance;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

class FinanceLogicTest {
    static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Test void csvEscapesCommasQuotesAndNewlines() {
        assertEquals("plain", CsvWriter.cell("plain"));
        assertEquals("\"a,b\"", CsvWriter.cell("a,b"));
        assertEquals("\"say \"\"hi\"\"\"", CsvWriter.cell("say \"hi\""));
        assertEquals("\"line1\nline2\"", CsvWriter.cell("line1\nline2"));
        assertEquals("", CsvWriter.cell(null));
    }

    @Test void csvBlocksFormulaInjectionButKeepsNegativeNumbersNumeric() {
        assertEquals("'=HYPERLINK(\"x\")".replace("\"", "\"\"").length() > 0 ? "\"'=HYPERLINK(\"\"x\"\")\"" : "", CsvWriter.cell("=HYPERLINK(\"x\")"));
        assertEquals("'+91 98765", CsvWriter.cell("+91 98765"));
        assertEquals("'-2+3", CsvWriter.cell("-2+3"));
        assertEquals("'@SUM(A1)", CsvWriter.cell("@SUM(A1)"));
        assertEquals("-50.00", CsvWriter.cell(new BigDecimal("-50.00")));      // a real negative amount stays a number
        assertEquals("1500", CsvWriter.cell(1500));
        assertEquals("12.50", CsvWriter.cell(new BigDecimal("12.50")));
    }

    @Test void csvRowEndsWithCrLf() { assertEquals("a,b,\"c,d\"\r\n", CsvWriter.row("a", "b", "c,d")); }

    @Test void dateRangeConvertsLocalDaysToUtc() {
        DateRange r = DateRange.of(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), IST);
        assertEquals(LocalDateTime.of(2026, 10, 31, 18, 30), r.startUtc());          // 00:00 IST = 18:30 UTC the day before
        assertEquals(LocalDateTime.of(2026, 11, 30, 18, 30), r.endUtcExclusive());   // end of 30 Nov IST, exclusive
    }

    @Test void dateRangeRejectsBadPeriods() {
        assertThrows(IllegalArgumentException.class, () -> DateRange.of(LocalDate.of(2026, 11, 5), LocalDate.of(2026, 11, 4), IST));
        assertThrows(IllegalArgumentException.class, () -> DateRange.of(LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 2), IST));   // 367 days
        assertDoesNotThrow(() -> DateRange.of(LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 1), IST));                              // exactly 366 days is allowed
        assertThrows(IllegalArgumentException.class, () -> DateRange.of(null, LocalDate.of(2026, 1, 1), IST));
        assertDoesNotThrow(() -> DateRange.of(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), IST));      // exactly 365 days
    }

    @Test void revenueIsBucketedByBusinessDayAndEmptyDaysAppear() {
        var list = List.of(
                new RevenueBuckets.Payment(LocalDateTime.of(2026, 11, 1, 19, 0), new BigDecimal("500.00")),   // 00:30 IST on 2 Nov
                new RevenueBuckets.Payment(LocalDateTime.of(2026, 11, 2, 10, 0), new BigDecimal("250.50")),   // 15:30 IST on 2 Nov
                new RevenueBuckets.Payment(LocalDateTime.of(2026, 11, 3, 17, 59), new BigDecimal("100.00")),  // 23:29 IST on 3 Nov
                new RevenueBuckets.Payment(LocalDateTime.of(2026, 11, 3, 18, 30), new BigDecimal("999.00"))); // 00:00 IST on 4 Nov: outside range
        var days = RevenueBuckets.byDay(list, IST, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 3));
        assertEquals(3, days.size());
        assertEquals(new BigDecimal("0.00"), days.get(0).amount());
        assertEquals(new BigDecimal("750.50"), days.get(1).amount());
        assertEquals(2, days.get(1).payments());
        assertEquals(new BigDecimal("100.00"), days.get(2).amount());
    }
}
