package com.paymentgateway.exception;

/** Thrown by the Order/Transaction state machines when an illegal transition is attempted (e.g. refunding a FAILED transaction). */
public class InvalidStateTransitionException extends RuntimeException {
    public InvalidStateTransitionException(String message) {
        super(message);
    }
}
