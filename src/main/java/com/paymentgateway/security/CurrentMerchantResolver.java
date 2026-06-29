package com.paymentgateway.security;

import com.paymentgateway.entity.Merchant;
import com.paymentgateway.exception.ResourceNotFoundException;
import com.paymentgateway.repository.MerchantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Loads the full Merchant entity for the currently authenticated principal. Controllers need
 * the entity (not just the lightweight UserDetails) to pass into services that check
 * ownership/role against entity associations.
 */
@Component
@RequiredArgsConstructor
public class CurrentMerchantResolver {

    private final MerchantRepository merchantRepository;

    public Merchant resolve() {
        MerchantPrincipal principal = (MerchantPrincipal) SecurityContextHolder.getContext()
                .getAuthentication().getPrincipal();
        return merchantRepository.findById(principal.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Merchant not found"));
    }
}
