package com.business.bikerental.common;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Tiny per-instance time-based cache for expensive owner-dashboard aggregates. Not for anything customers see. */
public final class TtlCache {
    private record Entry(Object value, long expiresAtMillis) {}

    private final ConcurrentHashMap<String, Entry> map = new ConcurrentHashMap<>();
    private final LongSupplier clock;

    public TtlCache() { this(System::currentTimeMillis); }

    TtlCache(LongSupplier clock) { this.clock = clock; }

    @SuppressWarnings("unchecked")
    public <T> T get(String key, long ttlMillis, Supplier<T> loader) {
        long now = clock.getAsLong();
        Entry e = map.get(key);
        if (e != null && e.expiresAtMillis() > now) return (T) e.value();
        T value = loader.get();
        map.put(key, new Entry(value, now + ttlMillis));
        return value;
    }

    public void invalidate(String key) { map.remove(key); }
}
