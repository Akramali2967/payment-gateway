package com.paymentgateway.entity;

import com.paymentgateway.enums.TransactionStatus;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A single payment attempt against an Order. An Order can in principle have multiple
 * Transactions (e.g. a failed attempt followed by a successful retry), but only one
 * Transaction may ever reach CAPTURED for a given Order — enforced in TransactionService.
 */
@Getter
@Setter
@Entity
@Table(name = "transactions", indexes = {
        @Index(name = "idx_txn_order_id", columnList = "order_id"),
        @Index(name = "idx_txn_merchant_id", columnList = "merchant_id"),
        @Index(name = "idx_txn_status", columnList = "status"),
        @Index(name = "idx_txn_created_at", columnList = "created_at")
})
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Transaction extends Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    /**
     * Denormalized merchant reference. Without this, listing "all transactions for
     * merchant X" requires a join through Order on every query; with it, AdminService
     * and merchant-scoped queries can filter directly on an indexed column.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "merchant_id", nullable = false)
    private Merchant merchant;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TransactionStatus status;

    /** Populated only when status = FAILED; explains why capture was rejected. */
    private String failureReason;

    @Version
    private Long version;
}
