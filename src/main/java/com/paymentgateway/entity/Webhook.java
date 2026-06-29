package com.paymentgateway.entity;

import com.paymentgateway.enums.WebhookStatus;
import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

/**
 * A single outgoing notification attempt to a merchant's callback URL, fired whenever a
 * Transaction changes state. Each retry of the same logical event is a new row (not an
 * update) so the full delivery history is auditable.
 */
@Getter
@Setter
@Entity
@Table(name = "webhooks", indexes = {
        @Index(name = "idx_webhook_merchant_id", columnList = "merchant_id"),
        @Index(name = "idx_webhook_status", columnList = "status"),
        @Index(name = "idx_webhook_transaction_id", columnList = "transaction_id")
})
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Webhook extends Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "merchant_id", nullable = false)
    private Merchant merchant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transaction_id", nullable = false)
    private Transaction transaction;

    @Column(name = "target_url", nullable = false)
    private String targetUrl;

    /** JSON event payload sent in the request body, e.g. {"event":"payment.captured", ...} */
    @Lob
    @Column(name = "payload", nullable = false)
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private WebhookStatus status;

    /** Number of delivery attempts made so far (capped at 3 by WebhookService). */
    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "last_http_status")
    private Integer lastHttpStatus;

    @Column(name = "next_retry_at")
    private java.time.Instant nextRetryAt;
}
