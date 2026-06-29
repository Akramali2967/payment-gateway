package com.paymentgateway.enums;

/**
 * Lifecycle states of an Order. An Order starts PENDING and moves forward only —
 * the OrderService/TransactionService enforce that transitions never go backwards.
 */
public enum OrderStatus {
    PENDING,
    INITIATED,
    CAPTURED,
    FAILED,
    REFUNDED
}
