package com.paymentgateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Wires the Redis connection used by RateLimitService (token buckets) and OrderService
 * (idempotency-key cache). Without this bean, Spring Boot's autoconfigured RedisTemplate
 * would use the default JDK serializer, producing binary keys that aren't readable/debuggable
 * with `redis-cli GET` — StringRedisTemplate keeps everything human-readable UTF-8 strings.
 */
@Configuration
public class RedisConfig {

    @Bean
    public StringRedisTemplate stringRedisTemplate(RedisConnectionFactory connectionFactory) {
        return new StringRedisTemplate(connectionFactory);
    }
}
