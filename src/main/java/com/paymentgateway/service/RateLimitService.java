package com.paymentgateway.service;

import com.paymentgateway.enums.Plan;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Per-merchant token-bucket rate limiter backed by Redis. Each merchant has a bucket sized
 * to their plan's requests-per-minute quota; every request consumes one token, and the
 * bucket refills continuously at quota/60 tokens per second.
 *
 * The bucket state (tokens remaining + last refill timestamp) is read, refilled, and
 * decremented atomically inside a single Lua script executed by Redis (EVAL). Doing this in
 * plain RedisTemplate calls (GET then SET) would have a check-then-act race: two concurrent
 * requests could both read "1 token left" and both be allowed through, breaking the limit
 * under load. Lua scripts run atomically on the Redis server, eliminating that race entirely.
 */
@Slf4j
@Service
public class RateLimitService {

    private final StringRedisTemplate redisTemplate;
    private final Map<Plan, Integer> planLimits;
    private final DefaultRedisScript<List> tokenBucketScript;

    public RateLimitService(
            StringRedisTemplate redisTemplate,
            @Value("${rate-limit.plan-limits.basic}") int basicLimit,
            @Value("${rate-limit.plan-limits.pro}") int proLimit) {
        this.redisTemplate = redisTemplate;
        this.planLimits = Map.of(Plan.BASIC, basicLimit, Plan.PRO, proLimit);

        this.tokenBucketScript = new DefaultRedisScript<>();
        this.tokenBucketScript.setScriptText(TOKEN_BUCKET_LUA);
        this.tokenBucketScript.setResultType(List.class);
    }

    /**
     * Attempts to consume one request token for the merchant.
     *
     * @param merchantId merchant making the request
     * @param plan the merchant's subscription plan (determines bucket capacity)
     * @return RateLimitResult.allowed=true if the request may proceed; false with a
     *         retryAfterSeconds estimate otherwise
     */
    public RateLimitResult tryConsume(UUID merchantId, Plan plan) {
        int capacity = planLimits.get(plan);
        double refillPerSecond = capacity / 60.0;
        String key = "rate-limit:" + merchantId;
        long nowMillis = System.currentTimeMillis();

        try {
            List<Long> result = redisTemplate.execute(
                    tokenBucketScript,
                    List.of(key),
                    String.valueOf(capacity),
                    String.valueOf(refillPerSecond),
                    String.valueOf(nowMillis));
            boolean allowed = result.get(0) == 1L;
            long retryAfter = result.get(1);
            return new RateLimitResult(allowed, retryAfter);
        } catch (Exception ex) {
            // FAIL OPEN: if Redis is unreachable, we let the request through rather than
            // taking down the entire API because of a non-critical dependency. The tradeoff
            // is that a Redis outage temporarily disables rate limiting; we judge that
            // preferable to a full outage of the payment API. This is logged so it's visible.
            log.error("Rate limiter unavailable, failing open for merchant {}: {}", merchantId, ex.getMessage());
            return new RateLimitResult(true, 0);
        }
    }

    public record RateLimitResult(boolean allowed, long retryAfterSeconds) {}

    // KEYS[1] = bucket key. ARGV: capacity, refillPerSecond, nowMillis.
    // Bucket is stored as a Redis hash {tokens, ts}. On each call we lazily refill based on
    // elapsed time since the last call, then try to take one token.
    private static final String TOKEN_BUCKET_LUA = """
            local key = KEYS[1]
            local capacity = tonumber(ARGV[1])
            local refillPerSecond = tonumber(ARGV[2])
            local now = tonumber(ARGV[3])

            local bucket = redis.call('HMGET', key, 'tokens', 'ts')
            local tokens = tonumber(bucket[1])
            local ts = tonumber(bucket[2])

            if tokens == nil then
              tokens = capacity
              ts = now
            end

            local elapsedSeconds = math.max(0, (now - ts) / 1000)
            tokens = math.min(capacity, tokens + (elapsedSeconds * refillPerSecond))

            local allowed = 0
            local retryAfter = 0
            if tokens >= 1 then
              tokens = tokens - 1
              allowed = 1
            else
              retryAfter = math.ceil((1 - tokens) / refillPerSecond)
            end

            redis.call('HMSET', key, 'tokens', tostring(tokens), 'ts', tostring(now))
            redis.call('EXPIRE', key, 120)

            return {allowed, retryAfter}
            """;
}
