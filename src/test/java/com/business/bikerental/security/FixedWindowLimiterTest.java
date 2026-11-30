package com.business.bikerental.security;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class FixedWindowLimiterTest {
    @Test
    void allowsUpToTheLimitThenBlocksUntilTheWindowRolls() {
        AtomicLong now = new AtomicLong(0);
        var l = new FixedWindowLimiter(3, 60_000, now::get);
        assertTrue(l.tryAcquire("a")); assertTrue(l.tryAcquire("a")); assertTrue(l.tryAcquire("a"));
        assertFalse(l.tryAcquire("a"));
        now.set(59_999); assertFalse(l.tryAcquire("a"));
        now.set(60_000); assertTrue(l.tryAcquire("a"));
    }

    @Test
    void keysAreIndependent() {
        var l = new FixedWindowLimiter(1, 60_000, () -> 0L);
        assertTrue(l.tryAcquire("ip1"));
        assertFalse(l.tryAcquire("ip1"));
        assertTrue(l.tryAcquire("ip2"));
    }
}
