package com.business.bikerental.finance;

import com.business.bikerental.common.BusinessSettings;
import com.business.bikerental.common.exception.ApiException;
import java.io.IOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Owner-only reports. Contains customer names/phones in the CSVs: every export is audit-logged by the controller. */
@Service
@Transactional(readOnly = true)
public class FinanceReportService {
    public static final int MAX_CSV_ROWS = 50_000;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final JdbcTemplate jdbc;
    private final BusinessSettings settings;

    public FinanceReportService(JdbcTemplate jdbc, BusinessSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    public ZoneId zone() { return settings.zone(); }

    public Map<String, Object> summary(DateRange r) {
        Map<String, Object> m = new LinkedHashMap<>();
        var paid = jdbc.queryForMap("SELECT COALESCE(SUM(amount),0) AS total, COUNT(*) AS n FROM payments WHERE status = 'CAPTURED' AND captured_at >= ? AND captured_at < ?",
                r.startUtc(), r.endUtcExclusive());
        BigDecimal collected = (BigDecimal) paid.get("total");
        long payments = ((Number) paid.get("n")).longValue();
        long bookings = jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE status IN ('CONFIRMED','COMPLETED') AND created_at >= ? AND created_at < ?",
                Long.class, r.startUtc(), r.endUtcExclusive());
        m.put("from", r.from().toString());
        m.put("to", r.to().toString());
        m.put("collected", collected);
        m.put("payments", payments);
        m.put("bookings", bookings);
        m.put("averageBooking", bookings == 0 ? BigDecimal.ZERO : jdbc.queryForObject(
                "SELECT COALESCE(AVG(total_amount),0) FROM bookings WHERE status IN ('CONFIRMED','COMPLETED') AND created_at >= ? AND created_at < ?",
                BigDecimal.class, r.startUtc(), r.endUtcExclusive()));
        // Point-in-time figures (not limited to the period):
        m.put("balanceToCollect", jdbc.queryForObject("SELECT COALESCE(SUM(balance_amount),0) FROM bookings WHERE status = 'CONFIRMED'", BigDecimal.class));
        m.put("depositsOnActiveRentals", jdbc.queryForObject(
                "SELECT COALESCE(SUM(deposit_amount),0) FROM bookings WHERE status = 'CONFIRMED' AND fulfilment_status IN ('DELIVERED','RENTAL_ACTIVE','RETURN_PENDING')", BigDecimal.class));
        var refunds = jdbc.queryForMap("SELECT COALESCE(SUM(amount),0) AS total, COUNT(*) AS n FROM payments WHERE status = 'REFUND_REQUIRED'");
        m.put("refundsOwed", refunds.get("total"));
        m.put("refundsOwedCount", ((Number) refunds.get("n")).longValue());
        return m;
    }

    public List<RevenueBuckets.Day> daily(DateRange r) {
        List<RevenueBuckets.Payment> rows = jdbc.query(
                "SELECT captured_at, amount FROM payments WHERE status = 'CAPTURED' AND captured_at >= ? AND captured_at < ?",
                (rs, i) -> new RevenueBuckets.Payment(rs.getObject("captured_at", LocalDateTime.class), rs.getBigDecimal("amount")),
                r.startUtc(), r.endUtcExclusive());
        return RevenueBuckets.byDay(rows, zone(), r.from(), r.to());
    }

    /** Booking-wise income. @return number of data rows written. */
    public int writeBookingsCsv(DateRange r, Writer out) throws IOException {
        ZoneId zone = zone();
        List<Object[]> rows = jdbc.query("""
                SELECT b.reference, b.created_at, b.start_at, b.end_at, b.customer_name, b.customer_phone, m.name AS bike, b.status, b.billed_days,
                       b.rental_amount, b.delivery_amount, b.discount_amount, b.tax_amount, b.deposit_amount, b.total_amount,
                       (SELECT COALESCE(SUM(p.amount),0) FROM payments p WHERE p.booking_id = b.id AND p.status = 'CAPTURED') AS paid_online
                FROM bookings b JOIN bike_models m ON m.id = b.model_id
                WHERE b.status IN ('CONFIRMED','COMPLETED','CANCELLED') AND b.created_at >= ? AND b.created_at < ?
                ORDER BY b.created_at, b.id LIMIT 50001""",
                (rs, i) -> {
                    BigDecimal total = rs.getBigDecimal("total_amount"), paid = rs.getBigDecimal("paid_online");
                    return new Object[]{rs.getString("reference"), local(rs.getObject("created_at", LocalDateTime.class), zone),
                            local(rs.getObject("start_at", LocalDateTime.class), zone), local(rs.getObject("end_at", LocalDateTime.class), zone),
                            rs.getString("customer_name"), rs.getString("customer_phone"), rs.getString("bike"), rs.getString("status"),
                            rs.getInt("billed_days"), rs.getBigDecimal("rental_amount"), rs.getBigDecimal("delivery_amount"),
                            rs.getBigDecimal("discount_amount"), rs.getBigDecimal("tax_amount"), rs.getBigDecimal("deposit_amount"),
                            total, paid, total.subtract(paid).max(BigDecimal.ZERO)};
                }, r.startUtc(), r.endUtcExclusive());
        if (rows.size() > MAX_CSV_ROWS) throw tooLarge();
        out.write(CsvWriter.BOM);
        out.write(CsvWriter.row("Booking", "Booked at", "Pickup", "Return", "Customer", "Phone", "Bike", "Status", "Days", "Rental", "Delivery",
                "Discount", "Tax", "Deposit", "Total", "Paid online", "Balance due"));
        for (Object[] row : rows) out.write(CsvWriter.row(row));
        return rows.size();
    }

    public int writePaymentsCsv(DateRange r, Writer out) throws IOException {
        ZoneId zone = zone();
        List<Object[]> rows = jdbc.query("""
                SELECT p.id, b.reference, p.amount, p.currency, p.status, p.created_at, p.captured_at, p.razorpay_order_id, p.razorpay_payment_id
                FROM payments p JOIN bookings b ON b.id = p.booking_id
                WHERE p.created_at >= ? AND p.created_at < ? ORDER BY p.id LIMIT 50001""",
                (rs, i) -> new Object[]{rs.getLong("id"), rs.getString("reference"), rs.getBigDecimal("amount"), rs.getString("currency"), rs.getString("status"),
                        local(rs.getObject("created_at", LocalDateTime.class), zone), local(rs.getObject("captured_at", LocalDateTime.class), zone),
                        rs.getString("razorpay_order_id"), rs.getString("razorpay_payment_id")}, r.startUtc(), r.endUtcExclusive());
        if (rows.size() > MAX_CSV_ROWS) throw tooLarge();
        out.write(CsvWriter.BOM);
        out.write(CsvWriter.row("Payment", "Booking", "Amount", "Currency", "Status", "Created", "Captured", "Razorpay order", "Razorpay payment"));
        for (Object[] row : rows) out.write(CsvWriter.row(row));
        return rows.size();
    }

    private static String local(LocalDateTime utc, ZoneId zone) {
        return utc == null ? "" : STAMP.format(utc.atZone(ZoneOffset.UTC).withZoneSameInstant(zone));
    }

    private static ApiException tooLarge() {
        return new ApiException(HttpStatus.BAD_REQUEST, "RANGE_TOO_LARGE", "That period has more than " + MAX_CSV_ROWS + " rows. Choose a shorter period.");
    }
}
