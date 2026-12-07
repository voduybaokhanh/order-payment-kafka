package com.orderflow.order;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.orderflow.common.events.PaymentProcessed;
import com.orderflow.common.events.Topics;

@Component
class PaymentResultListener {

    private final OrderService service;

    PaymentResultListener(OrderService service) {
        this.service = service;
    }

    @KafkaListener(topics = Topics.PAYMENTS_PROCESSED)
    void onPaymentProcessed(PaymentProcessed event) {
        service.applyPayment(event);
    }
}
