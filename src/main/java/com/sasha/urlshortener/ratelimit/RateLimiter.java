package com.sasha.urlshortener.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);
    private static final String KEY_PREFIX = "rate:create:";

    private final StringRedisTemplate redis;
    private final int maxRequests;
    private final long windowSeconds;

    public RateLimiter(StringRedisTemplate redis,
                       @Value("${app.rate-limit.max-creates}") int maxRequests,
                       @Value("${app.rate-limit.window}") Duration window) {
        this.redis = redis;
        this.maxRequests = maxRequests;
        this.windowSeconds = window.toSeconds();
    }

    public Result tryAcquire(String clientId) {
        long now = Instant.now().getEpochSecond();
        long window = now / windowSeconds;
        long secondsUntilReset = windowSeconds - (now % windowSeconds);
        String key = KEY_PREFIX + clientId + ":" + window;

        try {
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1) {
                redis.expire(key, Duration.ofSeconds(windowSeconds * 2));
            }
            long used = count == null ? 0 : count;
            return new Result(used <= maxRequests, maxRequests,
                    Math.max(0, maxRequests - used), secondsUntilReset);

        } catch (DataAccessException e) {
            log.warn("Rate limiter unavailable, allowing request from {}: {}", clientId, e.getMessage());
            return new Result(true, maxRequests, maxRequests, secondsUntilReset);
        }
    }

    public record Result(boolean allowed, int limit, long remaining, long retryAfterSeconds) { }
}