package com.paymentgateway.exception;

/** Thrown when a requested entity (Order, Transaction, Merchant, ...) does not exist or is not visible to the caller. */
public class ResourceNotFoundException extends RuntimeException {
    public ResourceNotFoundException(String message) {
        super(message);
    }
}
