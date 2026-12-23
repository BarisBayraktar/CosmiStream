/*
 * CosmiStream Notifier
 * Copyright (C) 2026 CosmiStream contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file in the repository root.
 */
package app.cosmistream.notifier;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/** In-memory limiter: at most one event per key per interval, plus a global sliding-window cap. Thread-safe. */
final class RateLimiter {
    private final long perKeyIntervalMs;
    private final int globalMax;
    private final long globalWindowMs;
    private final LongSupplier clock;
    private final Map<String, Long> lastByKey = new HashMap<>();
    private final Deque<Long> global = new ArrayDeque<>();

    RateLimiter(long perKeyIntervalMs, int globalMax, long globalWindowMs, LongSupplier clock) {
        this.perKeyIntervalMs = perKeyIntervalMs;
        this.globalMax = globalMax;
        this.globalWindowMs = globalWindowMs;
        this.clock = clock;
    }

    /** Records the event and returns 0 if allowed, otherwise the number of seconds to wait (at least 1). */
    synchronized long tryAcquire(String key) {
        long now = clock.getAsLong();
        while (!global.isEmpty() && global.peekFirst() <= now - globalWindowMs) global.pollFirst();
        if (lastByKey.size() > 10_000) lastByKey.values().removeIf(t -> t <= now - perKeyIntervalMs);
        Long last = lastByKey.get(key);
        if (last != null && now - last < perKeyIntervalMs) return seconds(perKeyIntervalMs - (now - last));
        if (global.size() >= globalMax) return seconds(global.peekFirst() + globalWindowMs - now);
        lastByKey.put(key, now);
        global.addLast(now);
        return 0;
    }

    private static long seconds(long ms) {
        return Math.max(1, (ms + 999) / 1000);
    }
}
