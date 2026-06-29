package com.paymentgateway.repository;

import com.paymentgateway.entity.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    // Reuse detection: when a token's family is compromised, every token issued from the
    // same login chain must be revoked in one shot so the attacker's rotated copy is dead too.
    @Modifying
    @Query("update RefreshToken r set r.revoked = true where r.familyId = :familyId")
    void revokeAllByFamilyId(@Param("familyId") UUID familyId);

    @Modifying
    @Query("update RefreshToken r set r.revoked = true where r.merchant.id = :merchantId")
    void revokeAllByMerchantId(@Param("merchantId") UUID merchantId);
}
