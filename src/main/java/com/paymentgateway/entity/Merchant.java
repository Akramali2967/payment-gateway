package com.paymentgateway.entity;

import com.paymentgateway.enums.Plan;
import com.paymentgateway.enums.Role;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/**
 * A business registered on the platform. This is the tenant root of the system: every Order,
 * Transaction and Webhook belongs to exactly one Merchant. Merchants authenticate with
 * email+password (JWT issued on login) and are scoped to their own data unless they are ADMIN.
 */
@Getter
@Setter
@Entity
@Table(name = "merchants", indexes = {
        @Index(name = "idx_merchant_email", columnList = "email", unique = true),
        @Index(name = "idx_merchant_api_key", columnList = "api_key", unique = true)
})
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Merchant extends Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true)
    private String email;

    /** BCrypt-hashed password. Never store plaintext. */
    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "business_name", nullable = false)
    private String businessName;

    /**
     * Public API key issued at registration, used by merchant-facing API clients
     * to identify themselves on server-to-server calls. Indexed + unique for fast lookup.
     */
    @Column(name = "api_key", nullable = false, unique = true)
    private String apiKey;

    /** Callback URL the WebhookService delivers transaction-state-change events to. */
    @Column(name = "callback_url")
    private String callbackUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Plan plan;

    /**
     * Soft-delete / suspension flag. We never hard-delete a merchant (financial records
     * must be retained); ADMIN can instead flip this to false to block all access immediately.
     */
    @Column(name = "is_active", nullable = false)
    private boolean active;
}
