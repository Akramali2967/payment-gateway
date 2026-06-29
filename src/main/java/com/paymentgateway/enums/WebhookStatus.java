package com.paymentgateway.enums;

/** Delivery status of a single webhook attempt sent to a merchant's callback URL. */
public enum WebhookStatus {
    PENDING,
    DELIVERED,
    FAILED,
    EXHAUSTED // all retries used up, will not be retried again
}
