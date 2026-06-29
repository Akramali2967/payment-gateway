package com.paymentgateway.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * A persisted refresh token issued to a Merchant on login. Storing these server-side (rather
 * than trusting a stateless refresh JWT) is what makes rotation + reuse detection possible:
 * we can mark a token "used" and revoke its whole family the instant it is replayed.
 */
@Getter
@Setter
@Entity
@Table(name = "refresh_tokens", indexes = {
        @Index(name = "idx_refresh_token_hash", columnList = "token_hash", unique = true),
        @Index(name = "idx_refresh_merchant_id", columnList = "merchant_id")
})
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RefreshToken extends Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "merchant_id", nullable = false)
    private Merchant merchant;

    /** SHA-256 hash of the raw refresh token; we never store the raw secret. */
    @Column(name = "token_hash", nullable = false, unique = true)
    private String tokenHash;

    /**
     * Links every token in a rotation chain back to the original login. When reuse of an
     * already-rotated token is detected, we revoke every RefreshToken sharing this family id.
     */
    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** Set the moment this token is exchanged for a new one, or on logout/reuse-detection. */
    @Column(name = "revoked", nullable = false)
    private boolean revoked;
}
