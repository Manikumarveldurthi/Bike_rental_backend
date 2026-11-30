package com.business.bikerental.admin;

import com.business.bikerental.common.BusinessSettings;
import com.business.bikerental.common.TtlCache;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.common.response.PageResult;
import com.business.bikerental.delivery.DeliveryStateMachine;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AdminQueryService {
    public record BookingRow(String reference, String customerName, String customerPhone, String customerEmail, String bikeName,
                             Instant pickup, @JsonProperty("return") Instant returnAt, String status, String fulfilmentStatus,
                             BigDecimal totalAmount, BigDecimal advanceAmount, BigDecimal balanceAmount, boolean deliveryRequested,
                             String deliveryAddress, String mapsUrl, Instant createdAt) {}

    public record CustomerRow(long id, String fullName, String email, String phone, boolean emailVerified, boolean enabled,
                              Instant createdAt, long bookingCount) {}

    private final JdbcTemplate jdbc;
    private final BusinessSettings settings;
    private final TtlCache cache = new TtlCache();   // owner aggregates may lag up to 60s; keeps the dashboard cheap at scale

    public AdminQueryService(JdbcTemplate jdbc, BusinessSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    public Map<String, Object> dashboard() {
        return cache.get("dashboard", 60_000L, this::computeDashboard);
    }

    private Map<String, Object> computeDashboard() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        ZonedDateTime localNow = ZonedDateTime.now(settings.zone());
        LocalDateTime dayStart = localNow.toLocalDate().atStartOfDay(settings.zone()).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        LocalDateTime monthStart = localNow.toLocalDate().withDayOfMonth(1).atStartOfDay(settings.zone()).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();

        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Long> bikes = new LinkedHashMap<>();
        jdbc.query("SELECT status, COUNT(*) c FROM bikes GROUP BY status", rs -> { bikes.put(rs.getString("status"), rs.getLong("c")); });
        out.put("bikesByStatus", bikes);
        out.put("customers", jdbc.queryForObject("SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id = ur.role_id WHERE r.name = 'CUSTOMER'", Long.class));
        out.put("totalBookings", jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE status IN ('CONFIRMED','COMPLETED')", Long.class));
        out.put("todaysBookings", jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE status IN ('CONFIRMED','COMPLETED') AND created_at >= ?", Long.class, dayStart));
        out.put("activeRentals", jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE status = 'CONFIRMED' AND fulfilment_status IN ('RENTAL_ACTIVE','RETURN_PENDING')", Long.class));
        out.put("upcomingDeliveries", jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE status = 'CONFIRMED' AND fulfilment_status IN ('CONFIRMED','ASSIGNED','OUT_FOR_DELIVERY','FAILED_DELIVERY') AND start_at >= ?", Long.class, now.minusHours(2)));
        out.put("completedRentals", jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE status = 'COMPLETED'", Long.class));
        out.put("cancelledBookings", jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE status = 'CANCELLED'", Long.class));
        out.put("totalRevenue", jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM payments WHERE status = 'CAPTURED'", BigDecimal.class));
        out.put("monthRevenue", jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM payments WHERE status = 'CAPTURED' AND captured_at >= ?", BigDecimal.class, monthStart));
        out.put("refundsRequired", jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE status = 'REFUND_REQUIRED'", Long.class));
        out.put("popularBikes", jdbc.queryForList("""
                SELECT m.name AS name, t.bookings AS bookings
                FROM (SELECT model_id, COUNT(*) AS bookings FROM bookings WHERE status IN ('CONFIRMED','COMPLETED')
                      GROUP BY model_id ORDER BY bookings DESC LIMIT 5) t
                JOIN bike_models m ON m.id = t.model_id ORDER BY t.bookings DESC, m.name"""));
        return out;
    }

    public PageResult<BookingRow> bookings(String q, String status, int page, int size) {
        size = PageResult.clampSize(size);
        if (q != null && !q.isBlank()) return searchBookings(q, status, size);
        page = PageResult.clampPage(page);
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) { where.append(" AND b.status = ?"); args.add(status); }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM bookings b" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args); pageArgs.add(size); pageArgs.add(page * size);
        List<BookingRow> rows = jdbc.query(BOOKING_SELECT + where + " ORDER BY b.id DESC LIMIT ? OFFSET ?", (rs, i) -> mapBooking(rs), pageArgs.toArray());
        return new PageResult<>(rows, total == null ? 0 : total, page, size);
    }

    /**
     * Search = "starts with" on reference, customer name or phone. Each column is looked up through its OWN index and the
     * hits are combined: a single OR + ORDER BY id LIMIT makes MySQL walk the whole table backwards when matches are rare
     * (measured: 113 ms vs 0.5 ms at 300k bookings). Returns at most `size` newest matches, so there is no paging.
     */
    private PageResult<BookingRow> searchBookings(String q, String status, int size) {
        String term = q.trim();
        if (term.length() < 2) return new PageResult<>(List.of(), 0, 0, size);
        String like = like(term);
        boolean byStatus = status != null && !status.isBlank();
        List<Object> args = new ArrayList<>(List.of(like, size, like, size, like, size));
        if (byStatus) args.add(status);
        args.add(size);
        List<BookingRow> rows = jdbc.query(BOOKING_SELECT + """
                 JOIN ((SELECT id FROM bookings WHERE reference LIKE ? LIMIT ?)
                       UNION (SELECT id FROM bookings WHERE customer_name LIKE ? LIMIT ?)
                       UNION (SELECT id FROM bookings WHERE customer_phone LIKE ? LIMIT ?)) hit ON hit.id = b.id""" + (byStatus ? " WHERE b.status = ?" : "")
                + " ORDER BY b.id DESC LIMIT ?", (rs, i) -> mapBooking(rs), args.toArray());
        return new PageResult<>(rows, rows.size(), 0, size);
    }

    public BookingRow booking(String reference) {
        return jdbc.query(BOOKING_SELECT + " WHERE b.reference = ?", (rs, i) -> mapBooking(rs), reference).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND", "Booking not found"));
    }

    public PageResult<CustomerRow> customers(String q, int page, int size) {
        size = PageResult.clampSize(size);
        if (q != null && !q.isBlank()) return searchCustomers(q, size);
        page = PageResult.clampPage(page);
        // Unfiltered total counts role rows only (no 1M-row join) and is cached: measured 1,140 ms uncached join vs ~76 ms.
        Long total = cache.get("customersTotal", 60_000L, () -> jdbc.queryForObject(
                "SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id = ur.role_id AND r.name = 'CUSTOMER'", Long.class));
        List<CustomerRow> rows = jdbc.query(CUSTOMER_SELECT + CUSTOMER_FROM + " ORDER BY u.id DESC LIMIT ? OFFSET ?",
                (rs, i) -> mapCustomer(rs), size, page * size);
        return new PageResult<>(rows, total == null ? 0 : total, page, size);
    }

    /** Same per-column index strategy as booking search: "starts with" name, email or phone; newest `size` matches. */
    private PageResult<CustomerRow> searchCustomers(String q, int size) {
        String term = q.trim();
        if (term.length() < 2) return new PageResult<>(List.of(), 0, 0, size);
        String like = like(term);
        List<CustomerRow> rows = jdbc.query(CUSTOMER_SELECT + """
                FROM users u
                JOIN ((SELECT id FROM users WHERE full_name LIKE ? LIMIT ?)
                      UNION (SELECT id FROM users WHERE email LIKE ? LIMIT ?)
                      UNION (SELECT id FROM users WHERE phone LIKE ? LIMIT ?)) hit ON hit.id = u.id
                JOIN user_roles ur ON ur.user_id = u.id JOIN roles r ON r.id = ur.role_id AND r.name = 'CUSTOMER'
                ORDER BY u.id DESC LIMIT ?""", (rs, i) -> mapCustomer(rs), like, size, like, size, like, size, size);
        return new PageResult<>(rows, rows.size(), 0, size);
    }

    private static final String CUSTOMER_SELECT = """
            SELECT u.id, u.full_name, u.email, u.phone, u.email_verified, u.enabled, u.created_at,
                   (SELECT COUNT(*) FROM bookings b WHERE b.user_id = u.id) AS booking_count """;
    private static final String CUSTOMER_FROM = """
            FROM users u JOIN user_roles ur ON ur.user_id = u.id JOIN roles r ON r.id = ur.role_id AND r.name = 'CUSTOMER'""";

    private static CustomerRow mapCustomer(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new CustomerRow(rs.getLong("id"), rs.getString("full_name"), rs.getString("email"), rs.getString("phone"),
                rs.getBoolean("email_verified"), rs.getBoolean("enabled"),
                rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC), rs.getLong("booking_count"));
    }

    private static final String BOOKING_SELECT = """
            SELECT b.reference, b.customer_name, b.customer_phone, b.customer_email, m.name AS bike_name, b.start_at, b.end_at,
                   b.status, b.fulfilment_status, b.total_amount, b.advance_amount, b.balance_amount, b.delivery_requested,
                   b.delivery_address, b.delivery_lat, b.delivery_lng, b.created_at
            FROM bookings b JOIN bike_models m ON m.id = b.model_id""";

    private static BookingRow mapBooking(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new BookingRow(rs.getString("reference"), rs.getString("customer_name"), rs.getString("customer_phone"),
                rs.getString("customer_email"), rs.getString("bike_name"),
                rs.getObject("start_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                rs.getObject("end_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                rs.getString("status"), rs.getString("fulfilment_status"), rs.getBigDecimal("total_amount"),
                rs.getBigDecimal("advance_amount"), rs.getBigDecimal("balance_amount"), rs.getBoolean("delivery_requested"),
                rs.getString("delivery_address"),
                DeliveryStateMachine.mapsUrl(rs.getBigDecimal("delivery_lat"), rs.getBigDecimal("delivery_lng"), rs.getString("delivery_address")),
                rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC));
    }

    private static String like(String q) {
        // "Starts with" (no leading wildcard) so MySQL can use the name/phone/email/reference indexes.
        return q.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }
}
