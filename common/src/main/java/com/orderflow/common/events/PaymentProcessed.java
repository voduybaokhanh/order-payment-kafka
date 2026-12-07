package com.orderflow.common.events;

import java.time.Instant;
import java.util.UUID;

/** Published by payment-service once an order's payment is decided. Key = orderId. */
public record PaymentProcessed(
        UUID eventId,
        UUID orderId,
        Status status,
        String reason,
        Instant occurredAt) {

    public enum Status { PAID, DECLINED }
}
