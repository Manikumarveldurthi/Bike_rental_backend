package com.business.bikerental.booking;

import static org.junit.jupiter.api.Assertions.*;

import com.business.bikerental.availability.AvailabilityService.Window;
import com.business.bikerental.common.exception.ApiException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Requires Docker (Testcontainers MySQL 8.4). Proves the no-double-booking guarantee under real concurrency. */
@SpringBootTest(properties = {
        "spring.cache.type=none",
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration"})
@Testcontainers
class HoldConcurrencyTest {
    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    @Autowired HoldService holds;
    @Autowired JdbcTemplate jdbc;

    private long seq = System.nanoTime();

    private long seedModel(int bikeCount) {
        jdbc.update("INSERT INTO bike_categories (name, slug) VALUES (?, ?)", "T" + seq, "t" + seq);
        long cat = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO bike_models (category_id, name, brand, engine_cc, transmission, price_per_day) VALUES (?, 'Race', 'X', 100, 'MANUAL', 100)", cat);
        long model = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        for (int i = 0; i < bikeCount; i++) {
            jdbc.update("INSERT INTO bikes (model_id, registration_no) VALUES (?, ?)", model, "R" + (seq++));
        }
        return model;
    }

    private long seedUser() {
        long n = seq++;
        jdbc.update("INSERT INTO users (email, phone, full_name, password_hash, created_at, updated_at) VALUES (?, ?, 'T', 'x', NOW(6), NOW(6))",
                "race" + n + "@t.io", String.valueOf(n % 1_000_000_000_0L));
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private int race(int threads, long model, Window window) throws Exception {
        List<Long> users = new ArrayList<>();
        for (int i = 0; i < threads; i++) users.add(seedUser());
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (Long uid : users) {
            results.add(pool.submit(() -> {
                go.await();
                try {
                    holds.createHold(uid, "key-" + uid + "-0000", model, window);
                    return true;
                } catch (ApiException e) {
                    assertEquals(409, e.getStatus().value());
                    return false;
                }
            }));
        }
        go.countDown();
        int ok = 0;
        for (Future<Boolean> f : results) if (f.get(60, TimeUnit.SECONDS)) ok++;
        pool.shutdown();
        return ok;
    }

    private Window window(int startOffsetHours, int lengthHours) {
        LocalDateTime s = LocalDateTime.now(ZoneOffset.UTC).plusDays(5).truncatedTo(ChronoUnit.DAYS).plusHours(startOffsetHours);
        return new Window(s, s.plusHours(lengthHours));
    }

    @Test
    void twentyConcurrentRequestsForOneBikeYieldExactlyOneHold() throws Exception {
        long model = seedModel(1);
        assertEquals(1, race(20, model, window(9, 4)));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM booking_holds WHERE model_id = ?", Integer.class, model));
    }

    @Test
    void twentyConcurrentRequestsForThreeBikesYieldExactlyThreeHoldsOnDistinctBikes() throws Exception {
        long model = seedModel(3);
        assertEquals(3, race(20, model, window(9, 4)));
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(DISTINCT bike_id) FROM booking_holds WHERE model_id = ?", Integer.class, model));
    }

    @Test
    void sameIdempotencyKeyReturnsTheSameHold() {
        long model = seedModel(2);
        long uid = seedUser();
        var first = holds.createHold(uid, "idem-key-12345", model, window(9, 4));
        var second = holds.createHold(uid, "idem-key-12345", model, window(9, 4));
        assertEquals(first.holdId(), second.holdId());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM booking_holds WHERE model_id = ?", Integer.class, model));
    }
}
