package com.orderflow.payment;

/** Broker did not acknowledge an event; the surrounding DB transaction is rolled back and the record is retried. */
class EventPublishException extends RuntimeException {

    EventPublishException(String message, Throwable cause) {
        super(message, cause);
    }
}
