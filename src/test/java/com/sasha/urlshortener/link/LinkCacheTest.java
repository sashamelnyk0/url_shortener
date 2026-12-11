package com.sasha.urlshortener.link;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LinkCacheTest {

    private static final Duration DEFAULT_TTL = Duration.ofHours(24);

    @Mock StringRedisTemplate redis;
    @Mock ValueOperations<String, String> valueOps;

    LinkCache cache;

    @BeforeEach
    void setUp() {
        cache = new LinkCache(redis, DEFAULT_TTL);
    }

    @Test
    void linkWithoutExpiryGetsDefaultTtl() {
        var link = new Link("abc1234", "https://github.com", null);

        assertThat(cache.ttlFor(link)).isEqualTo(DEFAULT_TTL);
    }

    @Test
    void ttlNeverOutlivesTheLinkItself() {
        var link = new Link("abc1234", "https://github.com", Instant.now().plus(Duration.ofHours(2)));

        assertThat(cache.ttlFor(link))
                .isLessThanOrEqualTo(Duration.ofHours(2))
                .isGreaterThan(Duration.ofMinutes(119));
    }

    @Test
    void linkExpiringLaterThanDefaultGetsDefaultTtl() {
        var link = new Link("abc1234", "https://github.com", Instant.now().plus(Duration.ofDays(30)));

        assertThat(cache.ttlFor(link)).isEqualTo(DEFAULT_TTL);
    }

    @Test
    void expiredLinkIsNotWrittenToRedis() {
        var link = new Link("abc1234", "https://github.com", Instant.now().minusSeconds(60));

        cache.put(link);

        verify(redis, never()).opsForValue();
    }

    @Test
    void redisDownOnReadActsLikeCacheMiss() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenThrow(new RedisConnectionFailureException("Redis is down"));

        assertThat(cache.get("abc1234")).isEmpty();
    }

    @Test
    void redisDownOnWriteDoesNotThrow() {
        when(redis.opsForValue()).thenReturn(valueOps);
        org.mockito.Mockito.doThrow(new RedisConnectionFailureException("Redis is down"))
                .when(valueOps).set(anyString(), anyString(), any(Duration.class));

        assertThatCode(() -> cache.put(new Link("abc1234", "https://github.com", null)))
                .doesNotThrowAnyException();
    }
}