package com.paymentgateway.exception;

/** Thrown when an idempotency key is replayed with a DIFFERENT request body than the original — a client bug, not a safe retry. */
public class DuplicateIdempotencyKeyException extends RuntimeException {
    public DuplicateIdempotencyKeyException(String message) {
        super(message);
    }
}
