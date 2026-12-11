package com.sasha.urlshortener.link;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Component
public class ClickCounter {

    private static final Logger log = LoggerFactory.getLogger(ClickCounter.class);

    static final String PENDING_KEY = "clicks:pending";
    private static final String BATCH_KEY_PREFIX = "clicks:batch:";

    private final StringRedisTemplate redis;
    private final HashOperations<String, String, String> hash;

    public ClickCounter(StringRedisTemplate redis) {
        this.redis = redis;
        this.hash = redis.opsForHash();
    }

    public void increment(String code) {
        try {
            hash.increment(PENDING_KEY, code, 1);
        } catch (DataAccessException e) {
            log.warn("Could not count click for '{}': {}", code, e.getMessage());
        }
    }

    public long pending(String code) {
        try {
            String value = hash.get(PENDING_KEY, code);
            return value == null ? 0 : Long.parseLong(value);
        } catch (DataAccessException e) {
            return 0;
        }
    }

    public Optional<String> claimBatch() {
        try {
            if (!Boolean.TRUE.equals(redis.hasKey(PENDING_KEY))) {
                return Optional.empty();
            }
            String batchKey = BATCH_KEY_PREFIX + UUID.randomUUID();
            redis.rename(PENDING_KEY, batchKey);
            return Optional.of(batchKey);
        } catch (DataAccessException e) {
            log.debug("No click batch claimed: {}", e.getMessage());
            return Optional.empty();
        }
    }

    public Map<String, Long> readBatch(String batchKey) {
        Map<String, Long> counts = new HashMap<>();
        hash.entries(batchKey).forEach((code, value) -> counts.put(code, Long.parseLong(value)));
        return counts;
    }

    public void deleteBatch(String batchKey) {
        redis.delete(batchKey);
    }

    public void restoreBatch(String batchKey, Map<String, Long> counts) {
        counts.forEach((code, count) -> hash.increment(PENDING_KEY, code, count));
        redis.delete(batchKey);
    }
}