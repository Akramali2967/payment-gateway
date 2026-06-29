package com.paymentgateway.service;

import com.paymentgateway.enums.Plan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimitServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    private RateLimitService rateLimitService;

    @BeforeEach
    void setUp() {
        rateLimitService = new RateLimitService(redisTemplate, 60, 300);
    }

    @Test
    void tryConsume_whenBucketHasTokens_allowsRequest() {
        when(redisTemplate.execute(any(RedisScript.class), any(List.class), any(), any(), any()))
                .thenReturn(List.of(1L, 0L));

        var result = rateLimitService.tryConsume(UUID.randomUUID(), Plan.BASIC);

        assertThat(result.allowed()).isTrue();
    }

    @Test
    void tryConsume_whenBucketEmpty_rejectsWithRetryAfter() {
        when(redisTemplate.execute(any(RedisScript.class), any(List.class), any(), any(), any()))
                .thenReturn(List.of(0L, 5L));

        var result = rateLimitService.tryConsume(UUID.randomUUID(), Plan.BASIC);

        assertThat(result.allowed()).isFalse();
        assertThat(result.retryAfterSeconds()).isEqualTo(5L);
    }

    @Test
    void tryConsume_whenRedisUnavailable_failsOpenAndAllowsRequest() {
        when(redisTemplate.execute(any(RedisScript.class), any(List.class), any(), any(), any()))
                .thenThrow(new RuntimeException("connection refused"));

        var result = rateLimitService.tryConsume(UUID.randomUUID(), Plan.PRO);

        assertThat(result.allowed()).isTrue();
    }
}
