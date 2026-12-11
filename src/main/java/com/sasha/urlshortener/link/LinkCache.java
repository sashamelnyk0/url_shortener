package com.sasha.urlshortener.link;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

@Component
public class LinkCache {

    private static final Logger log = LoggerFactory.getLogger(LinkCache.class);
    private static final String KEY_PREFIX = "link:";

    private final StringRedisTemplate redis;
    private final Duration defaultTtl;

    public LinkCache(StringRedisTemplate redis,
                     @Value("${app.cache-ttl}") Duration defaultTtl) {
        this.redis = redis;
        this.defaultTtl = defaultTtl;
    }

    public Optional<String> get(String code) {
        try {
            return Optional.ofNullable(redis.opsForValue().get(key(code)));
        } catch (DataAccessException e) {
            log.warn("Redis read failed for '{}', falling back to DB: {}", code, e.getMessage());
            return Optional.empty();
        }
    }

    public void put(Link link) {
        Duration ttl = ttlFor(link);
        if (ttl.isZero() || ttl.isNegative()) {
            return;
        }
        try {
            redis.opsForValue().set(key(link.getShortCode()), link.getOriginalUrl(), ttl);
        } catch (DataAccessException e) {
            log.warn("Redis write failed for '{}': {}", link.getShortCode(), e.getMessage());
        }
    }

    public void evict(String code) {
        try {
            redis.delete(key(code));
        } catch (DataAccessException e) {
            log.warn("Redis evict failed for '{}': {}", code, e.getMessage());
        }
    }

    Duration ttlFor(Link link) {
        if (link.getExpiresAt() == null) {
            return defaultTtl;
        }
        Duration untilExpiry = Duration.between(Instant.now(), link.getExpiresAt());
        return untilExpiry.compareTo(defaultTtl) < 0 ? untilExpiry : defaultTtl;
    }

    private static String key(String code) {
        return KEY_PREFIX + code;
    }
}