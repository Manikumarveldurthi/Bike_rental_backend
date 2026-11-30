package com.business.bikerental.payment;

import static org.junit.jupiter.api.Assertions.*;

import com.business.bikerental.availability.AvailabilityService.Window;
import com.business.bikerental.booking.BookingDtos.*;
import com.business.bikerental.booking.BookingService;
import com.business.bikerental.booking.HoldService;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.payment.PaymentDtos.*;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Requires Docker. Gateway is faked; signatures, SQL and state transitions are real. */
@SpringBootTest(properties = {
        "spring.cache.type=none",
        "app.razorpay.key-id=rzp_test_x", "app.razorpay.key-secret=keysecret", "app.razorpay.webhook-secret=whsec",
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration"})
@Testcontainers
@Import(PaymentFlowTest.FakeGateway.class)
class PaymentFlowTest {
    static final AtomicInteger ORDERS = new AtomicInteger();

    @TestConfiguration
    static class FakeGateway {
        @Bean @Primary
        RazorpayClient fakeRazorpay() { return (paise, cur, receipt) -> "order_fake_" + ORDERS.incrementAndGet(); }
    }

    @Container @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    @Autowired HoldService holds;
    @Autowired BookingService bookings;
    @Autowired PaymentService payments;
    @Autowired JdbcTemplate jdbc;

    private long seq = System.nanoTime();

    private long uid() {
        long n = seq++;
        jdbc.update("INSERT INTO users (email, phone, full_name, password_hash, created_at, updated_at) VALUES (?, ?, 'T', 'x', NOW(6), NOW(6))",
                "pay" + n + "@t.io", String.valueOf(n % 10_000_000_000L));
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private BookingView newBooking(long user) {
        jdbc.update("INSERT INTO bike_categories (name, slug) VALUES (?, ?)", "P" + seq, "p" + seq);
        long cat = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO bike_models (category_id, name, brand, engine_cc, transmission, price_per_day) VALUES (?, 'PM', 'X', 100, 'MANUAL', 250)", cat);
        long model = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO bikes (model_id, registration_no) VALUES (?, ?)", model, "P" + (seq++));
        LocalDateTime s = LocalDateTime.now(ZoneOffset.UTC).plusDays(8).truncatedTo(ChronoUnit.DAYS).plusHours(9);
        var hold = holds.createHold(user, "pay-hold-" + seq, model, new Window(s, s.plusHours(5)));
        return bookings.create(user, "pay-book-" + seq, new CreateBookingRequest(hold.holdId(), "T U", "9876543210", "t@t.io", false, null, null));
    }

    private static String sig(String order, String pay) { return RazorpaySignature.hmacHex(order + "|" + pay, "keysecret"); }

    @Test
    void createOrderIsIdempotentAndUsesServerAmount() {
        long u = uid(); var b = newBooking(u);
        var o1 = payments.createOrder(u, b.reference());
        var o2 = payments.createOrder(u, b.reference());
        assertEquals(o1.orderId(), o2.orderId());
        assertEquals(25000L, o1.amountPaise());      // 1 day x 250 INR, from the DB, not the client
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE booking_id = ?", Integer.class, b.id()));
    }

    @Test
    void validSignatureConfirmsBookingAndRepeatVerifyIsHarmless() {
        long u = uid(); var b = newBooking(u);
        var o = payments.createOrder(u, b.reference());
        payments.verify(u, new VerifyRequest(o.orderId(), "pay_1" + seq, sig(o.orderId(), "pay_1" + seq)));
        assertEquals("CONFIRMED", bookings.getForUser(b.reference(), u, false).status());
        payments.verify(u, new VerifyRequest(o.orderId(), "pay_1" + seq, sig(o.orderId(), "pay_1" + seq)));
        assertEquals("CAPTURED", jdbc.queryForObject("SELECT status FROM payments WHERE razorpay_order_id = ?", String.class, o.orderId()));
    }

    @Test
    void forgedSignatureIsRejectedAndBookingStaysUnpaid() {
        long u = uid(); var b = newBooking(u);
        var o = payments.createOrder(u, b.reference());
        var ex = assertThrows(ApiException.class, () -> payments.verify(u, new VerifyRequest(o.orderId(), "pay_x", "deadbeef")));
        assertEquals("INVALID_SIGNATURE", ex.getCode());
        assertEquals("PENDING_PAYMENT", bookings.getForUser(b.reference(), u, false).status());
    }

    @Test
    void cannotVerifyAnotherCustomersOrder() {
        long u = uid(), other = uid(); var b = newBooking(u);
        var o = payments.createOrder(u, b.reference());
        assertEquals(404, assertThrows(ApiException.class,
                () -> payments.verify(other, new VerifyRequest(o.orderId(), "pay_y", sig(o.orderId(), "pay_y")))).getStatus().value());
    }

    @Test
    void webhookNeedsValidSignatureAndIsIdempotent() {
        long u = uid(); var b = newBooking(u);
        var o = payments.createOrder(u, b.reference());
        String body = "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_w" + seq + "\",\"order_id\":\"" + o.orderId() + "\"}}}}";
        assertFalse(payments.handleWebhook(body, "bad", "evt_" + seq));
        assertEquals("PENDING_PAYMENT", bookings.getForUser(b.reference(), u, false).status());
        String good = RazorpaySignature.hmacHex(body, "whsec");
        assertTrue(payments.handleWebhook(body, good, "evt_" + seq));
        assertTrue(payments.handleWebhook(body, good, "evt_" + seq));            // duplicate delivery
        assertEquals("CONFIRMED", bookings.getForUser(b.reference(), u, false).status());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM payment_events WHERE event_id = ?", Integer.class, "evt_" + seq));
    }

    @Test
    void paymentAfterWindowExpiryIsFlaggedForRefundNotConfirmed() {
        long u = uid(); var b = newBooking(u);
        var o = payments.createOrder(u, b.reference());
        jdbc.update("UPDATE bookings SET payment_due_by = ? WHERE id = ?", LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1), b.id());
        var ex = assertThrows(ApiException.class, () -> payments.verify(u, new VerifyRequest(o.orderId(), "pay_late" + seq, sig(o.orderId(), "pay_late" + seq))));
        assertEquals("REFUND_REQUIRED", ex.getCode());
        assertEquals("REFUND_REQUIRED", jdbc.queryForObject("SELECT status FROM payments WHERE razorpay_order_id = ?", String.class, o.orderId()));
        assertEquals("PENDING_PAYMENT", bookings.getForUser(b.reference(), u, false).status());
    }
}
