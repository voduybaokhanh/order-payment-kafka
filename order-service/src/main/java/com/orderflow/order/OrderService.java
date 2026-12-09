package com.orderflow.order;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderflow.common.events.OrderCreated;
import com.orderflow.common.events.PaymentProcessed;
import com.orderflow.common.events.ReceiptReady;
import com.orderflow.common.events.Topics;

@Service
class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orders;
    private final OutboxRepository outbox;
    private final ObjectMapper json;
    private final Clock clock;

    OrderService(OrderRepository orders, OutboxRepository outbox, ObjectMapper json, Clock clock) {
        this.orders = orders;
        this.outbox = outbox;
        this.json = json;
        this.clock = clock;
    }

    /**
     * Saves the order and its OrderCreated outbox row in one transaction; OutboxRelay publishes it.
     * The order is accepted even when Kafka is down, and an event is never lost or published for a rolled-back order.
     */
    @Transactional
    Order create(String customerId, BigDecimal amount) {
        Instant now = clock.instant();
        Order order = orders.save(new Order(UUID.randomUUID(), customerId, amount, now));

        var event = new OrderCreated(UUID.randomUUID(), order.getId(), customerId, amount, now);
        outbox.save(new OutboxEvent(event.eventId(), Topics.ORDERS_CREATED, order.getId().toString(),
                toJson(event), now));
        log.info("order.created orderId={} customerId={} amount={}", order.getId(), customerId, amount);
        return order;
    }

    private String toJson(OrderCreated event) {
        try {
            return json.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize OrderCreated for " + event.orderId(), e);
        }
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

    /**
     * Stores the receipt key. Idempotent: the same key again is a no-op. An unknown order throws, so the SQS
     * message is not deleted and ends in the DLQ after maxReceiveCount.
     */
    @Transactional
    void attachReceipt(ReceiptReady event) {
        Order order = get(event.orderId());
        if (event.receiptKey().equals(order.getReceiptKey())) {
            log.info("order.receipt.ignored orderId={} receiptKey={} reason=already-stored",
                    order.getId(), event.receiptKey());
            return;
        }
        if (order.getReceiptKey() != null) {
            log.warn("order.receipt.replaced orderId={} oldKey={} newKey={}",
                    order.getId(), order.getReceiptKey(), event.receiptKey());
        }
        order.setReceiptKey(event.receiptKey());
        log.info("order.receipt.stored orderId={} receiptKey={}", order.getId(), event.receiptKey());
    }
}
