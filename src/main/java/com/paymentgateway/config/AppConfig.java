package com.paymentgateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestTemplate;

/**
 * Misc application-wide beans.
 * Without @EnableJpaAuditing, the @CreatedDate/@LastModifiedDate fields on Auditable would
 * stay null forever — Spring Data only populates them when auditing is explicitly switched on.
 * Without @EnableAsync, WebhookService's @Async dispatch would run synchronously on the
 * request thread, blocking the API response on the merchant's callback URL responding.
 * Without @EnableScheduling, the webhook retry job's @Scheduled method would never fire.
 * Without the RestTemplate bean, WebhookService would have no HTTP client to deliver callbacks with.
 */
@Configuration
@EnableJpaAuditing
@EnableAsync
@EnableScheduling
public class AppConfig {

    @Bean
    public RestTemplate restTemplate() {
        return new RestTemplate();
    }
}
