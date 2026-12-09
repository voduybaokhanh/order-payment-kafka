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
    private final ReceiptArchiver receipts;

    OrderCreatedListener(PaymentService payments, ReceiptArchiver receipts) {
        this.payments = payments;
        this.receipts = receipts;
    }

    @KafkaListener(topics = Topics.ORDERS_CREATED)
    void onOrderCreated(OrderCreated event) {
        log.info("order.created.received orderId={} amount={}", event.orderId(), event.amount());
        // Runs after process() has committed, so an S3/SQS failure retries the record (then DLT) without losing the payment.
        receipts.archive(payments.process(event));
    }
}
