package com.paymentgateway.service;

import com.paymentgateway.dto.request.LoginRequest;
import com.paymentgateway.dto.request.RegisterRequest;
import com.paymentgateway.dto.response.AuthResponse;
import com.paymentgateway.entity.Merchant;
import com.paymentgateway.entity.RefreshToken;
import com.paymentgateway.enums.Plan;
import com.paymentgateway.enums.Role;
import com.paymentgateway.exception.MerchantSuspendedException;
import com.paymentgateway.repository.MerchantRepository;
import com.paymentgateway.repository.RefreshTokenRepository;
import com.paymentgateway.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Owns the full merchant identity lifecycle: registration, login, refresh-token rotation
 * with reuse detection, and logout. This is the only service allowed to mint or revoke
 * RefreshToken rows — keeping that mutation in one place is what makes the reuse-detection
 * invariant ("a token family is either fully alive or fully revoked") safe to reason about.
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final MerchantRepository merchantRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;

    @Value("${jwt.access-token-expiry-ms}")
    private long accessTokenExpiryMs;

    @Value("${jwt.refresh-token-expiry-ms}")
    private long refreshTokenExpiryMs;

    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Registers a new merchant.
     *
     * @param request email, password, business name
     * @return access token for immediate use (no refresh token here — caller must login separately,
     *         or we could issue one too; we choose to require login for clarity of audit trail)
     * @throws IllegalArgumentException if the email is already registered
     */
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (merchantRepository.existsByEmail(request.getEmail())) {
            throw new IllegalArgumentException("Email already registered");
        }

        Merchant merchant = Merchant.builder()
                .email(request.getEmail())
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .businessName(request.getBusinessName())
                .apiKey(generateApiKey())
                .role(Role.MERCHANT)
                .plan(Plan.BASIC)
                .active(true)
                .build();
        merchantRepository.save(merchant);

        String accessToken = jwtService.generateAccessToken(merchant.getId(), merchant.getEmail(), merchant.getRole().name());
        return AuthResponse.builder()
                .accessToken(accessToken)
                .tokenType("Bearer")
                .expiresInSeconds(accessTokenExpiryMs / 1000)
                .build();
    }

    /**
     * Authenticates a merchant and issues a fresh access token + a brand-new refresh-token
     * family. Delegates credential checking to Spring Security's AuthenticationManager so
     * password comparison logic lives in exactly one place (DaoAuthenticationProvider).
     *
     * @return access token (caller is responsible for setting the raw refresh token as an
     *         HttpOnly cookie — see AuthController)
     * @throws org.springframework.security.authentication.BadCredentialsException on bad creds
     * @throws MerchantSuspendedException if the merchant has been suspended by an admin
     */
    @Transactional
    public LoginResult login(LoginRequest request) {
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.getEmail(), request.getPassword()));

        Merchant merchant = merchantRepository.findByEmail(request.getEmail())
                .orElseThrow(() -> new BadCredentialsException("Invalid email or password"));

        if (!merchant.isActive()) {
            throw new MerchantSuspendedException("This merchant account has been suspended");
        }

        String accessToken = jwtService.generateAccessToken(merchant.getId(), merchant.getEmail(), merchant.getRole().name());
        // A brand new login starts a brand new rotation family.
        String rawRefreshToken = issueRefreshToken(merchant, UUID.randomUUID());

        AuthResponse response = AuthResponse.builder()
                .accessToken(accessToken)
                .tokenType("Bearer")
                .expiresInSeconds(accessTokenExpiryMs / 1000)
                .build();
        return new LoginResult(response, rawRefreshToken);
    }

    /**
     * Exchanges a refresh token for a new access token + a rotated refresh token.
     *
     * Rotation + reuse detection: every refresh token can be used exactly once. The moment it
     * is exchanged, it is marked revoked and a new token in the same "family" replaces it. If
     * someone ever presents an already-revoked token again — meaning either the legitimate
     * client double-submitted, or an attacker stole an old token from a prior leak — we cannot
     * tell which, so we treat it as a compromise and revoke the ENTIRE family. This forces the
     * real merchant to log in again, but it also kills any token the attacker is holding.
     *
     * @param rawRefreshToken the raw token value read from the HttpOnly cookie
     * @return new access token + new raw refresh token to set as the rotated cookie
     * @throws BadCredentialsException if the token is unknown, expired, or already revoked (reuse)
     */
    // noRollbackFor is essential here: on reuse detection we both revoke the family AND throw
    // BadCredentialsException to reject the request. Spring's default rollback rule would
    // otherwise roll back the revocation along with everything else in the transaction,
    // silently undoing the one write that reuse detection exists to make happen.
    @Transactional(noRollbackFor = BadCredentialsException.class)
    public LoginResult refresh(String rawRefreshToken) {
        String hash = hash(rawRefreshToken);
        RefreshToken existing = refreshTokenRepository.findByTokenHash(hash)
                .orElseThrow(() -> new BadCredentialsException("Invalid refresh token"));

        if (existing.isRevoked()) {
            // REUSE DETECTED: this exact token was already exchanged once before.
            // Nuke every token that ever descended from this login.
            refreshTokenRepository.revokeAllByFamilyId(existing.getFamilyId());
            throw new BadCredentialsException("Refresh token reuse detected — all sessions revoked");
        }

        if (existing.getExpiresAt().isBefore(Instant.now())) {
            throw new BadCredentialsException("Refresh token expired");
        }

        Merchant merchant = existing.getMerchant();
        if (!merchant.isActive()) {
            throw new MerchantSuspendedException("This merchant account has been suspended");
        }

        // Rotate: the old token is consumed and can never be used again.
        existing.setRevoked(true);
        refreshTokenRepository.save(existing);

        String newRawToken = issueRefreshToken(merchant, existing.getFamilyId());
        String accessToken = jwtService.generateAccessToken(merchant.getId(), merchant.getEmail(), merchant.getRole().name());

        AuthResponse response = AuthResponse.builder()
                .accessToken(accessToken)
                .tokenType("Bearer")
                .expiresInSeconds(accessTokenExpiryMs / 1000)
                .build();
        return new LoginResult(response, newRawToken);
    }

    /**
     * Server-side logout: revokes every refresh token in the merchant's family tied to the
     * presented token, so the cookie is useless even if the client never deletes it.
     *
     * @param rawRefreshToken token from the cookie being logged out
     */
    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenRepository.findByTokenHash(hash(rawRefreshToken))
                .ifPresent(token -> refreshTokenRepository.revokeAllByFamilyId(token.getFamilyId()));
    }

    private String issueRefreshToken(Merchant merchant, UUID familyId) {
        byte[] bytes = new byte[64];
        RANDOM.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        RefreshToken token = RefreshToken.builder()
                .merchant(merchant)
                .tokenHash(hash(rawToken))
                .familyId(familyId)
                .expiresAt(Instant.now().plusMillis(refreshTokenExpiryMs))
                .revoked(false)
                .build();
        refreshTokenRepository.save(token);
        return rawToken;
    }

    // We hash refresh tokens before persisting (SHA-256) so a DB leak alone doesn't hand out
    // usable sessions — same principle as never storing plaintext passwords.
    private String hash(String raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return Base64.getEncoder().encodeToString(digest.digest(raw.getBytes()));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String generateApiKey() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return "pk_live_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Pairs the JSON-serializable AuthResponse with the raw refresh token the controller must put in a cookie (never in the JSON body). */
    public record LoginResult(AuthResponse authResponse, String rawRefreshToken) {}
}
