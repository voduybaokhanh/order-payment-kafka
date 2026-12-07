package com.orderflow.payment;

import java.math.BigDecimal;
import java.util.UUID;

import com.orderflow.common.events.PaymentProcessed.Status;

/** External boundary: decides whether a payment goes through. May throw if the provider is unreachable. */
interface PaymentGateway {

    Decision decide(UUID orderId, BigDecimal amount);

    record Decision(Status status, String reason) {
    }
}
