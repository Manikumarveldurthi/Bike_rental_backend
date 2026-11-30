package com.business.bikerental.finance;

import com.business.bikerental.audit.AuditService;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.common.response.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Owner-only (SecurityConfig: /api/v1/admin/** requires ROLE_ADMIN). Dates are LOCAL business dates. */
@RestController
@RequestMapping("/api/v1/admin/finance")
public class FinanceController {
    private final FinanceReportService reports;
    private final AuditService audit;

    public FinanceController(FinanceReportService reports, AuditService audit) {
        this.reports = reports;
        this.audit = audit;
    }

    @GetMapping("/summary")
    public ApiResponse<Map<String, Object>> summary(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(reports.summary(range(from, to)));
    }

    @GetMapping("/daily")
    public ApiResponse<List<RevenueBuckets.Day>> daily(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(reports.daily(range(from, to)));
    }

    @GetMapping("/bookings.csv")
    public void bookingsCsv(Authentication auth, HttpServletResponse res,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) throws IOException {
        export(auth, res, "bookings", range(from, to), reports::writeBookingsCsv);
    }

    @GetMapping("/payments.csv")
    public void paymentsCsv(Authentication auth, HttpServletResponse res,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) throws IOException {
        export(auth, res, "payments", range(from, to), reports::writePaymentsCsv);
    }

    private interface CsvJob { int write(DateRange r, java.io.Writer w) throws IOException; }

    private void export(Authentication auth, HttpServletResponse res, String name, DateRange r, CsvJob job) throws IOException {
        // Build the whole file first: if it is too large we can still return a proper JSON error instead of a half-written download.
        java.io.StringWriter buffer = new java.io.StringWriter();
        int rows = job.write(r, buffer);
        audit.log((Long) auth.getPrincipal(), "EXPORT_CSV", "FINANCE", name, Map.of("from", r.from().toString(), "to", r.to().toString(), "rows", rows));
        res.setContentType("text/csv; charset=UTF-8");
        res.setHeader("Content-Disposition", "attachment; filename=\"" + name + "_" + r.from() + "_" + r.to() + ".csv\"");
        res.setHeader("Cache-Control", "no-store");                       // contains customer names and phone numbers
        PrintWriter w = new PrintWriter(res.getOutputStream(), false, StandardCharsets.UTF_8);
        w.write(buffer.toString());
        w.flush();
    }

    private DateRange range(LocalDate from, LocalDate to) {
        var zone = reports.zone();
        LocalDate end = to != null ? to : LocalDate.now(zone);
        LocalDate start = from != null ? from : end.minusDays(29);
        try {
            return DateRange.of(start, end, zone);
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_RANGE", e.getMessage());
        }
    }
}
