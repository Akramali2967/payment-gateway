package com.paymentgateway.security;

import com.paymentgateway.repository.MerchantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/** Bridges Spring Security's authentication machinery to our MerchantRepository. */
@Service
@RequiredArgsConstructor
public class MerchantUserDetailsService implements UserDetailsService {

    private final MerchantRepository merchantRepository;

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        return merchantRepository.findByEmail(email)
                .map(MerchantPrincipal::new)
                .orElseThrow(() -> new UsernameNotFoundException("No merchant with email " + email));
    }
}
