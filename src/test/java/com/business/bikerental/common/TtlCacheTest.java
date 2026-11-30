package com.business.bikerental.common;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class TtlCacheTest {
    @Test
    void loadsOnceWithinTtlThenReloadsAfterExpiry() {
        AtomicLong now = new AtomicLong(1000);
        AtomicInteger loads = new AtomicInteger();
        TtlCache cache = new TtlCache(now::get);
        assertEquals(1, (int) cache.get("k", 100, loads::incrementAndGet));
        now.set(1099);
        assertEquals(1, (int) cache.get("k", 100, loads::incrementAndGet));   // still fresh
        now.set(1100);
        assertEquals(2, (int) cache.get("k", 100, loads::incrementAndGet));   // expired
        cache.invalidate("k");
        assertEquals(3, (int) cache.get("k", 100, loads::incrementAndGet));
    }
}
