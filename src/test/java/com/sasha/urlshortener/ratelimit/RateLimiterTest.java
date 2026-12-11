package com.sasha.urlshortener.ratelimit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimiterTest {

    @Mock StringRedisTemplate redis;
    @Mock ValueOperations<String, String> valueOps;

    RateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        rateLimiter = new RateLimiter(redis, 3, Duration.ofMinutes(1));
        when(redis.opsForValue()).thenReturn(valueOps);
    }

    @Test
    void allowsRequestsUpToTheLimit() {
        when(valueOps.increment(anyString())).thenReturn(3L);

        var result = rateLimiter.tryAcquire("1.2.3.4");

        assertThat(result.allowed()).isTrue();
        assertThat(result.remaining()).isZero();
    }

    @Test
    void blocksRequestsOverTheLimit() {
        when(valueOps.increment(anyString())).thenReturn(4L);

        var result = rateLimiter.tryAcquire("1.2.3.4");

        assertThat(result.allowed()).isFalse();
        assertThat(result.retryAfterSeconds()).isBetween(1L, 60L);
    }

    @Test
    void setsExpiryOnlyOnFirstRequestOfWindow() {
        when(valueOps.increment(anyString())).thenReturn(1L);
        rateLimiter.tryAcquire("1.2.3.4");
        verify(redis).expire(anyString(), any(Duration.class));
    }

    @Test
    void doesNotResetExpiryOnLaterRequests() {
        when(valueOps.increment(anyString())).thenReturn(2L);
        rateLimiter.tryAcquire("1.2.3.4");
        verify(redis, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    void failsOpenWhenRedisIsDown() {
        when(valueOps.increment(anyString())).thenThrow(new RedisConnectionFailureException("down"));

        assertThat(rateLimiter.tryAcquire("1.2.3.4").allowed()).isTrue();
    }
}