package com.orderflow.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.orderflow.common.events.PaymentProcessed.Status;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "payments")
class Payment {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false, unique = true)
    private UUID orderId;

    @Column(nullable = false)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    private String reason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Payment() {
    }

    UUID getId() { return id; }
    UUID getOrderId() { return orderId; }
    BigDecimal getAmount() { return amount; }
    Status getStatus() { return status; }
    String getReason() { return reason; }
    Instant getCreatedAt() { return createdAt; }
}
