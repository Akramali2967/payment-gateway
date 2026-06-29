package com.paymentgateway.filter;

import com.paymentgateway.security.MerchantPrincipal;
import com.paymentgateway.service.RateLimitService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/**
 * Enforces the per-merchant request quota on every authenticated API call. Implemented as a
 * HandlerInterceptor (not a Filter) so it runs AFTER JwtAuthenticationFilter has populated the
 * SecurityContext — we need to know which merchant is calling before we can rate-limit them.
 */
@Component
@RequiredArgsConstructor
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimitService rateLimitService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof MerchantPrincipal principal)) {
            // Unauthenticated requests (e.g. /api/v1/auth/**) aren't rate-limited here;
            // Spring Security already governs what they can access.
            return true;
        }

        // MerchantPrincipal is rebuilt from the DB on every request (see
        // MerchantUserDetailsService), so principal.getPlan() always reflects the merchant's
        // current plan even if an admin changed it after the access token was issued.
        var result = rateLimitService.tryConsume(principal.getId(), principal.getPlan());
        if (!result.allowed()) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(result.retryAfterSeconds()));
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":\"Too Many Requests\",\"message\":\"Rate limit exceeded\"}");
            return false;
        }
        return true;
    }
}
