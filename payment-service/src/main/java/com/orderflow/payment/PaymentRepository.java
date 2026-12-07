package com.orderflow.payment;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findByOrderId(UUID orderId);

    /**
     * Insert that loses the unique-constraint race silently (returns 0) instead of throwing:
     * a thrown constraint violation would leave the Postgres transaction aborted and unable to re-read.
     */
    @Modifying
    @Query(value = """
            INSERT INTO payments (id, order_id, amount, status, reason, created_at)
            VALUES (:id, :orderId, :amount, :status, CAST(:reason AS varchar), :createdAt)
            ON CONFLICT (order_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("orderId") UUID orderId, @Param("amount") java.math.BigDecimal amount,
            @Param("status") String status, @Param("reason") String reason, @Param("createdAt") Instant createdAt);
}
