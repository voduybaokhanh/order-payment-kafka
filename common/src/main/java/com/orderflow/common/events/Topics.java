package com.orderflow.common.events;

public final class Topics {

    public static final String ORDERS_CREATED = "orders.created";
    public static final String PAYMENTS_PROCESSED = "payments.processed";

    /** Dead-letter topic of a topic; the single naming rule used by the error handler and topic declarations. */
    public static String dlt(String topic) {
        return topic + ".DLT";
    }

    private Topics() {
    }
}
