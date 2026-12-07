package com.orderflow.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.orderflow.common.events.OrderCreated;
import com.orderflow.common.events.Topics;

@Component
class OrderCreatedListener {

    private static final Logger log = LoggerFactory.getLogger(OrderCreatedListener.class);

    private final PaymentService payments;

    OrderCreatedListener(PaymentService payments) {
        this.payments = payments;
    }

    @KafkaListener(topics = Topics.ORDERS_CREATED)
    void onOrderCreated(OrderCreated event) {
        log.info("order.created.received orderId={} amount={}", event.orderId(), event.amount());
        payments.process(event);
    }
}
