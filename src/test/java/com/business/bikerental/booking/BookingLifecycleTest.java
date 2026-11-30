package com.business.bikerental.booking;

import static org.junit.jupiter.api.Assertions.*;

import com.business.bikerental.availability.AvailabilityService.Window;
import com.business.bikerental.booking.BookingDtos.*;
import com.business.bikerental.common.exception.ApiException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Requires Docker. Covers hold -> booking -> pay / cancel and the slot-release guarantees. */
@SpringBootTest(properties = {
        "spring.cache.type=none",
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration"})
@Testcontainers
class BookingLifecycleTest {
    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    @Autowired HoldService holds;
    @Autowired BookingService bookings;
    @Autowired JdbcTemplate jdbc;

    private long seq = System.nanoTime();

    private long seedModelWithOneBike() {
        jdbc.update("INSERT INTO bike_categories (name, slug) VALUES (?, ?)", "C" + seq, "c" + seq);
        long cat = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO bike_models (category_id, name, brand, engine_cc, transmission, price_per_day) VALUES (?, 'LC', 'X', 100, 'MANUAL', 100)", cat);
        long model = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO bikes (model_id, registration_no) VALUES (?, ?)", model, "L" + (seq++));
        return model;
    }

    private long seedUser() {
        long n = seq++;
        jdbc.update("INSERT INTO users (email, phone, full_name, password_hash, created_at, updated_at) VALUES (?, ?, 'T', 'x', NOW(6), NOW(6))",
                "life" + n + "@t.io", String.valueOf(n % 10_000_000_000L));
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private Window window() {
        LocalDateTime s = LocalDateTime.now(ZoneOffset.UTC).plusDays(7).truncatedTo(ChronoUnit.DAYS).plusHours(9);
        return new Window(s, s.plusHours(4));
    }

    private BookingView book(long uid, long holdId, String key) {
        return bookings.create(uid, key, new CreateBookingRequest(holdId, "Test User", "9876543210", "t@t.io", false, null, null));
    }

    @Test
    void bookingUsesServerPricesAndSecondBookingOnSameHoldIsRejected() {
        long model = seedModelWithOneBike(), uid = seedUser();
        var hold = holds.createHold(uid, "hold-key-0001", model, window());
        var b = book(uid, hold.holdId(), "book-key-0001");
        assertEquals("PENDING_PAYMENT", b.status());
        assertEquals(0, new java.math.BigDecimal("100").compareTo(b.quote().rentalAmount()));
        assertEquals(b.id(), book(uid, hold.holdId(), "book-key-0001").id());          // idempotent replay
        assertEquals(409, assertThrows(ApiException.class, () -> book(uid, hold.holdId(), "book-key-0002")).getStatus().value());
    }

    @Test
    void cancellingUnpaidBookingFreesTheSlotForSomeoneElse() {
        long model = seedModelWithOneBike(), a = seedUser(), c = seedUser();
        var hold = holds.createHold(a, "hold-key-0003", model, window());
        var b = book(a, hold.holdId(), "book-key-0003");
        assertThrows(ApiException.class, () -> holds.createHold(c, "hold-key-0004", model, window()));
        assertEquals("CANCELLED", bookings.cancelUnpaid(b.reference(), a, false).status());
        assertDoesNotThrow(() -> holds.createHold(c, "hold-key-0005", model, window()));
    }

    @Test
    void paidBookingPermanentlyBlocksTheSlotAndMarkPaidIsIdempotent() {
        long model = seedModelWithOneBike(), a = seedUser(), c = seedUser();
        var hold = holds.createHold(a, "hold-key-0006", model, window());
        var b = book(a, hold.holdId(), "book-key-0006");
        assertEquals("CONFIRMED", bookings.markPaid(b.id(), a).status());
        assertEquals("CONFIRMED", bookings.markPaid(b.id(), a).status());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bike_occupancy WHERE source_type='BOOKING' AND source_id=? AND expires_at IS NOT NULL", Integer.class, b.id()));
        assertThrows(ApiException.class, () -> holds.createHold(c, "hold-key-0007", model, window()));
        assertEquals(409, assertThrows(ApiException.class, () -> bookings.cancelUnpaid(b.reference(), a, false)).getStatus().value());
    }

    @Test
    void anotherCustomerCannotSeeOrUseMyHold() {
        long model = seedModelWithOneBike(), a = seedUser(), c = seedUser();
        var hold = holds.createHold(a, "hold-key-0008", model, window());
        assertEquals(404, assertThrows(ApiException.class, () -> book(c, hold.holdId(), "book-key-0008")).getStatus().value());
    }
}
