package com.kinetic.invitation.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class InvitationRateLimiter {

    public static final int MAX_REQUESTS_PER_WINDOW = 10;
    public static final long WINDOW_SECONDS = 60;
    public static final int MAX_TRACKED_KEYS = 10_000;
    private static final int CLEANUP_INTERVAL = 128;

    private final int maxRequestsPerWindow;
    private final long windowSeconds;
    private final int maxTrackedKeys;
    private final Clock clock;
    private final Map<String, Deque<Instant>> requestLog;
    private int acquireCount = 0;

    @Autowired
    public InvitationRateLimiter() {
        this(MAX_REQUESTS_PER_WINDOW, WINDOW_SECONDS, MAX_TRACKED_KEYS, Clock.systemUTC());
    }

    public InvitationRateLimiter(int maxRequestsPerWindow, long windowSeconds, int maxTrackedKeys, Clock clock) {
        if (maxRequestsPerWindow <= 0 || windowSeconds <= 0 || maxTrackedKeys <= 0) {
            throw new IllegalArgumentException("Rate limiter bounds must be positive");
        }
        this.maxRequestsPerWindow = maxRequestsPerWindow;
        this.windowSeconds = windowSeconds;
        this.maxTrackedKeys = maxTrackedKeys;
        this.clock = clock;
        this.requestLog = new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Deque<Instant>> eldest) {
                return size() > InvitationRateLimiter.this.maxTrackedKeys;
            }
        };
    }

    public synchronized boolean tryAcquire(String clientIp) {
        String key = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        Instant now = clock.instant();
        Instant windowStart = now.minusSeconds(windowSeconds);

        acquireCount++;
        if (acquireCount >= CLEANUP_INTERVAL || requestLog.size() >= maxTrackedKeys) {
            pruneExpiredEntries(windowStart);
            acquireCount = 0;
        }

        Deque<Instant> timestamps = requestLog.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(windowStart)) {
            timestamps.pollFirst();
        }

        if (timestamps.size() >= maxRequestsPerWindow) {
            return false;
        }

        timestamps.addLast(now);
        return true;
    }

    public synchronized void clear() {
        requestLog.clear();
        acquireCount = 0;
    }

    public synchronized int trackedKeyCount() {
        return requestLog.size();
    }

    private void pruneExpiredEntries(Instant windowStart) {
        Iterator<Map.Entry<String, Deque<Instant>>> iterator = requestLog.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Deque<Instant>> entry = iterator.next();
            Deque<Instant> deque = entry.getValue();
            if (deque.isEmpty() || deque.peekLast().isBefore(windowStart)) {
                iterator.remove();
            }
        }
    }
}
