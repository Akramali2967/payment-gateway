package com.paymentgateway.repository;

import com.paymentgateway.entity.Webhook;
import com.paymentgateway.enums.WebhookStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface WebhookRepository extends JpaRepository<Webhook, UUID> {

    // Polled by the @Scheduled retry job: every FAILED webhook whose backoff window has
    // elapsed is a candidate for the next retry attempt.
    List<Webhook> findByStatusAndNextRetryAtBefore(WebhookStatus status, Instant cutoff);
}
