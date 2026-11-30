package com.business.bikerental.security;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Per-key fixed-window request counter (pure, testable). Per backend instance: with N instances behind a load balancer
 * the effective limit is up to N x limit. Move to Redis when brute-force protection must be exact across instances.
 */
public final class FixedWindowLimiter {
    private record Window(long startMillis, int count) {}

    private final int limit;
    private final long windowMillis;
    private final LongSupplier clock;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public FixedWindowLimiter(int limit, long windowMillis) { this(limit, windowMillis, System::currentTimeMillis); }

    FixedWindowLimiter(int limit, long windowMillis, LongSupplier clock) {
        this.limit = limit;
        this.windowMillis = windowMillis;
        this.clock = clock;
    }

    /** @return true if this request is allowed. */
    public boolean tryAcquire(String key) {
        long now = clock.getAsLong();
        if (windows.size() > 20_000) windows.values().removeIf(w -> now - w.startMillis() >= windowMillis);   // bound memory
        boolean[] allowed = new boolean[1];
        windows.compute(key, (k, w) -> {
            if (w == null || now - w.startMillis() >= windowMillis) { allowed[0] = true; return new Window(now, 1); }
            if (w.count() >= limit) { allowed[0] = false; return w; }
            allowed[0] = true;
            return new Window(w.startMillis(), w.count() + 1);
        });
        return allowed[0];
    }

    public long windowSeconds() { return Math.max(1, windowMillis / 1000); }
}
