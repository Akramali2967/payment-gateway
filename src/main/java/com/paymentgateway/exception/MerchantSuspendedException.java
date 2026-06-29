package com.paymentgateway.exception;

/** Thrown when a suspended (is_active = false) merchant attempts any authenticated action. */
public class MerchantSuspendedException extends RuntimeException {
    public MerchantSuspendedException(String message) {
        super(message);
    }
}
