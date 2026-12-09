package com.orderflow.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "orders")
class Order {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private String customerId;

    @Column(nullable = false)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** S3 key of the receipt; null until payment-service reports it via SQS. */
    @Column(name = "receipt_key")
    private String receiptKey;

    protected Order() {
    }

    Order(UUID id, String customerId, BigDecimal amount, Instant createdAt) {
        this.id = id;
        this.customerId = customerId;
        this.amount = amount;
        this.status = OrderStatus.PENDING;
        this.createdAt = createdAt;
    }

    UUID getId() { return id; }
    String getCustomerId() { return customerId; }
    BigDecimal getAmount() { return amount; }
    OrderStatus getStatus() { return status; }
    Instant getCreatedAt() { return createdAt; }
    String getReceiptKey() { return receiptKey; }

    void setStatus(OrderStatus status) { this.status = status; }
    void setReceiptKey(String receiptKey) { this.receiptKey = receiptKey; }
}
