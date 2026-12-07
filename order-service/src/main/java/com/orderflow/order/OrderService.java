package com.orderflow.order;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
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
class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);
    private static final long PUBLISH_TIMEOUT_SECONDS = 10;

    private final OrderRepository orders;
    private final KafkaTemplate<String, Object> kafka;
    private final Clock clock;

    OrderService(OrderRepository orders, KafkaTemplate<String, Object> kafka, Clock clock) {
        this.orders = orders;
        this.kafka = kafka;
        this.clock = clock;
    }

    /**
     * Saves the order and waits for the broker ack inside the same transaction, so an order is never
     * committed without its event being accepted by Kafka.
     * shortcut: dual write (DB commit after Kafka ack can still fail), upgrade to a transactional outbox.
     */
    @Transactional
    Order create(String customerId, BigDecimal amount) {
        Instant now = clock.instant();
        Order order = orders.save(new Order(UUID.randomUUID(), customerId, amount, now));

        var event = new OrderCreated(UUID.randomUUID(), order.getId(), customerId, amount, now);
        try {
            kafka.send(Topics.ORDERS_CREATED, order.getId().toString(), event)
                    .get(PUBLISH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EventPublishException("Interrupted while publishing order.created for " + order.getId(), e);
        } catch (ExecutionException | TimeoutException e) {
            log.error("order.created.publish.failed orderId={} topic={}", order.getId(), Topics.ORDERS_CREATED, e);
            throw new EventPublishException("Could not publish order.created for " + order.getId(), e);
        }
        log.info("order.created orderId={} customerId={} amount={}", order.getId(), customerId, amount);
        return order;
    }

    @Transactional(readOnly = true)
    Order get(UUID orderId) {
        return orders.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    @Transactional(readOnly = true)
    List<Order> list(String customerId) {
        return customerId == null || customerId.isBlank()
                ? orders.findTop50ByOrderByCreatedAtDesc()
                : orders.findTop50ByCustomerIdOrderByCreatedAtDesc(customerId);
    }

    /**
     * Applies a payment result. Idempotent: only a PENDING order transitions, so a redelivered or
     * conflicting event never overwrites a final state.
     */
    @Transactional
    void applyPayment(PaymentProcessed event) {
        Order order = get(event.orderId());
        OrderStatus target = event.status() == PaymentProcessed.Status.PAID
                ? OrderStatus.PAID : OrderStatus.PAYMENT_FAILED;
        if (order.getStatus() != OrderStatus.PENDING) {
            log.info("order.payment.ignored orderId={} current={} incoming={} eventId={}",
                    order.getId(), order.getStatus(), target, event.eventId());
            return;
        }
        order.setStatus(target);
        log.info("order.payment.applied orderId={} status={} eventId={}", order.getId(), target, event.eventId());
    }
}
