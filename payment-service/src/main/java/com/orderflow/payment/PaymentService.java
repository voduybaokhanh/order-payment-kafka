package com.orderflow.payment;

import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.orderflow.common.events.OrderCreated;
import com.orderflow.common.events.PaymentProcessed;
import com.orderflow.common.events.Topics;

@Service
class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final long PUBLISH_TIMEOUT_SECONDS = 10;

    private final PaymentRepository payments;
    private final PaymentGateway gateway;
    private final KafkaTemplate<String, Object> kafka;
    private final Clock clock;

    PaymentService(PaymentRepository payments, PaymentGateway gateway, KafkaTemplate<String, Object> kafka, Clock clock) {
        this.payments = payments;
        this.gateway = gateway;
        this.kafka = kafka;
        this.clock = clock;
    }

    /**
     * Creates the payment once per order, then always publishes the result built from the stored row,
     * so a redelivery recovers a lost publish without charging twice. Any failure propagates to the
     * shared DefaultErrorHandler (retry, then DLT).
     * shortcut: dual write (DB commit after Kafka ack can still fail; redelivery re-publishes), upgrade to an outbox.
     */
    @Transactional
    Payment process(OrderCreated order) {
        Payment payment = payments.findByOrderId(order.orderId()).orElse(null);
        if (payment == null) {
            var decision = gateway.decide(order.orderId(), order.amount());
            int inserted = payments.insertIfAbsent(UUID.randomUUID(), order.orderId(), order.amount(),
                    decision.status().name(), decision.reason(), clock.instant());
            payment = payments.findByOrderId(order.orderId()).orElseThrow();
            if (inserted == 0) {
                log.info("payment.duplicate.race orderId={}", order.orderId());
            }
        } else {
            log.info("payment.duplicate orderId={} status={}", order.orderId(), payment.getStatus());
        }
        publish(payment);
        return payment;
    }

    private void publish(Payment payment) {
        var event = new PaymentProcessed(UUID.randomUUID(), payment.getOrderId(), payment.getStatus(),
                payment.getReason(), clock.instant());
        try {
            kafka.send(Topics.PAYMENTS_PROCESSED, payment.getOrderId().toString(), event)
                    .get(PUBLISH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EventPublishException("Interrupted while publishing payment.processed for " + payment.getOrderId(), e);
        } catch (ExecutionException | TimeoutException e) {
            log.error("payment.processed.publish.failed orderId={} topic={}", payment.getOrderId(),
                    Topics.PAYMENTS_PROCESSED, e);
            throw new EventPublishException("Could not publish payment.processed for " + payment.getOrderId(), e);
        }
        log.info("payment.processed orderId={} status={}", payment.getOrderId(), payment.getStatus());
    }
}
