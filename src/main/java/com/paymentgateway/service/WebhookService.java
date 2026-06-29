package com.paymentgateway.service;

import com.paymentgateway.entity.Transaction;
import com.paymentgateway.entity.Webhook;
import com.paymentgateway.enums.WebhookStatus;
import com.paymentgateway.repository.WebhookRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.util.List;

/**
 * Delivers transaction-state-change events to a merchant's registered callback URL, with
 * retries on failure. Dispatch is async so a slow/unresponsive merchant endpoint can never
 * slow down the API response the merchant is waiting on for their own request.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WebhookService {

    private final WebhookRepository webhookRepository;
    private final RestTemplate restTemplate;

    private static final int MAX_ATTEMPTS = 3;

    /**
     * Fires an event for a transaction state change. Runs on a separate thread pool
     * (@Async) so the calling TransactionService method returns to the HTTP caller
     * immediately, without waiting on the merchant's server to respond.
     *
     * @param transaction the transaction whose state just changed
     * @param eventName e.g. "payment.captured"
     */
    @Async
    @Transactional
    public void dispatchEvent(Transaction transaction, String eventName) {
        String callbackUrl = transaction.getMerchant().getCallbackUrl();
        if (callbackUrl == null || callbackUrl.isBlank()) {
            return; // merchant hasn't configured a webhook endpoint — nothing to deliver
        }

        String payload = buildPayload(transaction, eventName);
        Webhook webhook = Webhook.builder()
                .merchant(transaction.getMerchant())
                .transaction(transaction)
                .targetUrl(callbackUrl)
                .payload(payload)
                .status(WebhookStatus.PENDING)
                .attemptCount(0)
                .build();
        webhookRepository.save(webhook);

        attemptDelivery(webhook);
    }

    /**
     * Scheduled job that re-attempts every webhook whose backoff window has elapsed.
     * Runs every 30 seconds; in production this would be a distributed scheduler (e.g.
     * ShedLock) to avoid duplicate retries across multiple app instances.
     */
    @Scheduled(fixedDelay = 30_000)
    @Transactional
    public void retryFailedWebhooks() {
        List<Webhook> due = webhookRepository.findByStatusAndNextRetryAtBefore(WebhookStatus.FAILED, Instant.now());
        for (Webhook webhook : due) {
            attemptDelivery(webhook);
        }
    }

    private void attemptDelivery(Webhook webhook) {
        webhook.setAttemptCount(webhook.getAttemptCount() + 1);
        try {
            var response = restTemplate.postForEntity(webhook.getTargetUrl(), webhook.getPayload(), String.class);
            webhook.setLastHttpStatus(response.getStatusCode().value());
            if (response.getStatusCode().is2xxSuccessful()) {
                webhook.setStatus(WebhookStatus.DELIVERED);
            } else {
                scheduleOrExhaust(webhook);
            }
        } catch (RestClientException ex) {
            log.warn("Webhook delivery failed for {}: {}", webhook.getId(), ex.getMessage());
            scheduleOrExhaust(webhook);
        }
        webhookRepository.save(webhook);
    }

    // Exponential backoff: attempt 1 -> retry in 2s, attempt 2 -> 4s, attempt 3 -> 8s.
    // After MAX_ATTEMPTS the webhook is marked EXHAUSTED and never retried again — an
    // unbounded retry loop against a permanently dead endpoint would just waste resources.
    private void scheduleOrExhaust(Webhook webhook) {
        if (webhook.getAttemptCount() >= MAX_ATTEMPTS) {
            webhook.setStatus(WebhookStatus.EXHAUSTED);
            return;
        }
        long backoffSeconds = (long) Math.pow(2, webhook.getAttemptCount());
        webhook.setStatus(WebhookStatus.FAILED);
        webhook.setNextRetryAt(Instant.now().plusSeconds(backoffSeconds));
    }

    private String buildPayload(Transaction transaction, String eventName) {
        return """
                {"event":"%s","transactionId":"%s","orderId":"%s","amount":%s,"status":"%s"}
                """.formatted(
                eventName,
                transaction.getId(),
                transaction.getOrder().getId(),
                transaction.getAmount(),
                transaction.getStatus()
        ).strip();
    }
}
