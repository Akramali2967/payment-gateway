package com.paymentgateway.security;

import com.paymentgateway.entity.Merchant;
import com.paymentgateway.enums.Plan;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Spring Security's view of an authenticated Merchant. Wrapping the entity instead of using
 * it directly keeps persistence concerns (JPA) separate from the security context, and lets
 * us expose just the id/role/active fields that authorization checks actually need.
 */
@Getter
public class MerchantPrincipal implements UserDetails {

    private final UUID id;
    private final String email;
    private final String passwordHash;
    private final boolean active;
    private final String role;
    private final Plan plan;

    public MerchantPrincipal(Merchant merchant) {
        this.id = merchant.getId();
        this.email = merchant.getEmail();
        this.passwordHash = merchant.getPasswordHash();
        this.active = merchant.isActive();
        this.role = merchant.getRole().name();
        this.plan = merchant.getPlan();
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        // Prefixed with ROLE_ so @PreAuthorize("hasRole('ADMIN')") matches it.
        return List.of(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isEnabled() {
        // A suspended merchant fails authentication outright instead of reaching a controller.
        return active;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }
}
