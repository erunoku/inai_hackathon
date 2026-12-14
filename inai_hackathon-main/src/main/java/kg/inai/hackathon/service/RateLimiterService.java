package kg.inai.hackathon.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Simple sliding-window in-memory rate limiter for sensitive endpoints (TZ 14.1 #9).
 */
@Service
public class RateLimiterService {

    private final ConcurrentHashMap<String, Deque<Instant>> buckets = new ConcurrentHashMap<>();

    public boolean tryAcquire(String key, int maxRequests, Duration window) {
        return tryAcquire(key, maxRequests, window, Instant.now());
    }

    public boolean tryAcquire(String key, int maxRequests, Duration window, Instant now) {
        if (key == null || key.isBlank() || maxRequests <= 0) {
            return false;
        }
        Instant cutoff = now.minus(window);
        AtomicBoolean accepted = new AtomicBoolean();
        // Use the same per-key lock for updates and cleanup.
        buckets.compute(key, (ignored, existing) -> {
            Deque<Instant> timestamps = existing == null ? new ArrayDeque<>() : existing;
            timestamps.removeIf(timestamp -> timestamp.isBefore(cutoff));
            if (timestamps.size() < maxRequests) {
                timestamps.addLast(now);
                accepted.set(true);
            }
            return timestamps;
        });
        return accepted.get();
    }

    public void cleanupExpired(Duration maxAge) {
        if (maxAge.isNegative()) {
            throw new IllegalArgumentException("maxAge must not be negative");
        }
        Instant cutoff = Instant.now().minus(maxAge);
        // Concurrent requests can enter compute in a different order than their timestamps.
        // An empty queue also satisfies allMatch and is removed.
        for (String key : buckets.keySet()) {
            buckets.computeIfPresent(key, (ignored, timestamps) ->
                    timestamps.stream().allMatch(time -> time.isBefore(cutoff)) ? null : timestamps);
        }
    }

    @Scheduled(fixedDelayString = "PT15M")
    void cleanupPasswordResetRequests() {
        cleanupExpired(Duration.ofMinutes(15));
    }

    public int getBucketCount() {
        return buckets.size();
    }
}
