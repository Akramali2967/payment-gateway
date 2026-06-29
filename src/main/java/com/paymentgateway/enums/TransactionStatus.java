package com.paymentgateway.enums;

/** Lifecycle states of a single payment attempt (Transaction) against an Order. */
public enum TransactionStatus {
    INITIATED,
    CAPTURED,
    FAILED,
    REFUNDED
}
