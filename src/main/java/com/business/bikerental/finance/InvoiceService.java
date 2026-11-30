package com.business.bikerental.finance;

import com.business.bikerental.common.BusinessSettings;
import com.business.bikerental.common.exception.ApiException;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Invoice DATA (the PDF is drawn in the browser from this). All amounts come from the stored booking, never from the client.
 * Only paid (CONFIRMED/COMPLETED) bookings have an invoice, and only the booking's owner or an admin can read it.
 * NOTE: the number is "INV-" + booking reference. A statutory GST tax-invoice series is the owner's/accountant's decision.
 */
@Service
public class InvoiceService {
    public record Business(String legalName, String address, String gstin, String phone, String email) {}

    public record Invoice(String invoiceNumber, Instant issuedAt, String status, Business business, String customerName, String customerPhone,
                          String customerEmail, String bikeName, Instant pickup, @JsonProperty("return") Instant returnAt, int billedDays,
                          boolean deliveryRequested, String deliveryAddress, BigDecimal rental, BigDecimal delivery, BigDecimal discount,
                          BigDecimal tax, BigDecimal deposit, BigDecimal total, BigDecimal paidOnline, BigDecimal balanceDue) {}

    private final JdbcTemplate jdbc;
    private final BusinessSettings settings;

    public InvoiceService(JdbcTemplate jdbc, BusinessSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public Invoice invoice(String reference, Long userId, boolean admin) {
        // Ownership is checked BEFORE any invoice data is built (admins may read any; customers only their own).
        Long owner = jdbc.query("SELECT user_id FROM bookings WHERE reference = ?", (rs, i) -> rs.getLong("user_id"), reference).stream().findFirst().orElse(null);
        if (owner == null || (!admin && !owner.equals(userId))) throw notFound();
        return jdbc.query("""
                SELECT b.id, b.reference, b.status, b.created_at, b.customer_name, b.customer_phone, b.customer_email, m.name AS bike,
                       b.start_at, b.end_at, b.billed_days, b.delivery_requested, b.delivery_address, b.rental_amount, b.delivery_amount,
                       b.discount_amount, b.tax_amount, b.deposit_amount, b.total_amount,
                       (SELECT COALESCE(SUM(p.amount),0) FROM payments p WHERE p.booking_id = b.id AND p.status = 'CAPTURED') AS paid_online
                FROM bookings b JOIN bike_models m ON m.id = b.model_id WHERE b.reference = ?""", (rs, i) -> {
            String status = rs.getString("status");
            if (!"CONFIRMED".equals(status) && !"COMPLETED".equals(status)) {
                throw new ApiException(HttpStatus.CONFLICT, "NO_INVOICE", "An invoice is available once the booking is paid.");
            }
            BigDecimal total = rs.getBigDecimal("total_amount"), paid = rs.getBigDecimal("paid_online");
            boolean delivery = rs.getBoolean("delivery_requested");
            return new Invoice("INV-" + rs.getString("reference"), rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC), status,
                    new Business(settings.get("business.legal_name"), settings.get("business.address"), settings.get("business.gstin"),
                            settings.get("business.contact_phone"), settings.get("business.contact_email")),
                    rs.getString("customer_name"), rs.getString("customer_phone"), rs.getString("customer_email"), rs.getString("bike"),
                    rs.getObject("start_at", LocalDateTime.class).toInstant(ZoneOffset.UTC), rs.getObject("end_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                    rs.getInt("billed_days"), delivery, delivery ? rs.getString("delivery_address") : null,
                    rs.getBigDecimal("rental_amount"), rs.getBigDecimal("delivery_amount"), rs.getBigDecimal("discount_amount"),
                    rs.getBigDecimal("tax_amount"), rs.getBigDecimal("deposit_amount"), total, paid, total.subtract(paid).max(BigDecimal.ZERO));
        }, reference).stream().findFirst().orElseThrow(InvoiceService::notFound);
    }

    private static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND", "Booking not found"); }
}
