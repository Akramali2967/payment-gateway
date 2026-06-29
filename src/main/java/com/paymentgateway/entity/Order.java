package com.paymentgateway.entity;

import com.paymentgateway.enums.OrderStatus;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A payment intent created by a Merchant — "I want to charge a customer this much money."
 * An Order does not move money by itself; one or more Transactions are attempted against it.
 * Creation is idempotent: the (merchant_id, idempotency_key) pair is unique so retried
 * requests with the same key never create a second Order (see OrderService).
 */
@Getter
@Setter
@Entity
@Table(name = "orders", indexes = {
        @Index(name = "idx_order_merchant_id", columnList = "merchant_id"),
        @Index(name = "idx_order_status", columnList = "status"),
        @Index(name = "idx_order_created_at", columnList = "created_at"),
        @Index(name = "idx_order_idem_key", columnList = "merchant_id, idempotency_key", unique = true)
})
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Order extends Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "merchant_id", nullable = false)
    private Merchant merchant;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    /**
     * Client-supplied key (from the `Idempotency-Key` header) that de-duplicates order
     * creation requests. Scoped per-merchant since two different merchants may reuse the
     * same key independently.
     */
    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status;

    private String receiptId;

    /**
     * Optimistic lock. Two concurrent requests racing to transition the same Order
     * (e.g. a capture and a refund firing at once) will have one fail with
     * OptimisticLockException instead of silently corrupting the state.
     */
    @Version
    private Long version;
}
