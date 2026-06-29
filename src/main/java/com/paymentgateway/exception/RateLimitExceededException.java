package com.paymentgateway.exception;

import lombok.Getter;

/** Thrown by RateLimitService when a merchant's token bucket is empty. Carries the seconds to wait, used to set the Retry-After header. */
@Getter
public class RateLimitExceededException extends RuntimeException {
    private final long retryAfterSeconds;

    public RateLimitExceededException(long retryAfterSeconds) {
        super("Rate limit exceeded. Try again later.");
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
