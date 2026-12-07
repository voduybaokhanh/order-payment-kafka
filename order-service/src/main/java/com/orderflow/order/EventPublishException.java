package com.orderflow.order;

/** Broker did not acknowledge an event; the surrounding DB transaction is rolled back. */
class EventPublishException extends RuntimeException {

    EventPublishException(String message, Throwable cause) {
        super(message, cause);
    }
}
