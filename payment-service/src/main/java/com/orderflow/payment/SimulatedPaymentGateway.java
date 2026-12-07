package com.orderflow.payment;

import java.math.BigDecimal;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.orderflow.common.events.PaymentProcessed.Status;

@Component
class SimulatedPaymentGateway implements PaymentGateway {

    private static final BigDecimal LIMIT = new BigDecimal("10000");

    @Override
    public Decision decide(UUID orderId, BigDecimal amount) {
        if (amount.compareTo(LIMIT) > 0) {
            return new Decision(Status.DECLINED, "amount exceeds limit");
        }
        return new Decision(Status.PAID, null);
    }
}
