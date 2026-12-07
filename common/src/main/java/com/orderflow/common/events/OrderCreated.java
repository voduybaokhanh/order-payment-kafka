package com.orderflow.common.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Published by order-service after an order is stored. Key = orderId. */
public record OrderCreated(
        UUID eventId,
        UUID orderId,
        String customerId,
        BigDecimal amount,
        Instant occurredAt) {
}
