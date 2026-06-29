package com.paymentgateway.enums;

/**
 * Merchant subscription plan. Drives the per-minute request quota enforced by the
 * RateLimitService token bucket (see {@code application.yml: rate-limit.plan-limits}).
 */
public enum Plan {
    BASIC,
    PRO
}
