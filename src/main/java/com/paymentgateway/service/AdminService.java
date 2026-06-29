package com.paymentgateway.service;

import com.paymentgateway.dto.response.AnalyticsResponse;
import com.paymentgateway.dto.response.MerchantResponse;
import com.paymentgateway.entity.Merchant;
import com.paymentgateway.exception.ResourceNotFoundException;
import com.paymentgateway.repository.MerchantRepository;
import com.paymentgateway.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Platform-level operations available only to ADMIN-role merchants: viewing/suspending
 * any merchant and pulling cross-tenant analytics. Kept separate from MerchantService-style
 * self-service logic so the "I can see everything" capability is isolated and easy to audit.
 */
@Service
@RequiredArgsConstructor
public class AdminService {

    private final MerchantRepository merchantRepository;
    private final TransactionRepository transactionRepository;

    @Transactional(readOnly = true)
    public List<MerchantResponse> listMerchants() {
        return merchantRepository.findAll().stream().map(MerchantResponse::from).collect(Collectors.toList());
    }

    /**
     * Toggles a merchant's active flag. Suspending sets active=false, which both blocks
     * future logins (MerchantPrincipal#isEnabled) and is checked explicitly on token refresh.
     *
     * @throws ResourceNotFoundException if the merchant doesn't exist
     */
    @Transactional
    public MerchantResponse setMerchantActive(UUID merchantId, boolean active) {
        Merchant merchant = merchantRepository.findById(merchantId)
                .orElseThrow(() -> new ResourceNotFoundException("Merchant not found"));
        merchant.setActive(active);
        merchantRepository.save(merchant);
        return MerchantResponse.from(merchant);
    }

    @Transactional(readOnly = true)
    public AnalyticsResponse getAnalytics() {
        var counts = transactionRepository.countByStatusGrouped().stream()
                .collect(Collectors.toMap(c -> c.getStatus().name(), TransactionRepository.StatusCount::getCount));
        return AnalyticsResponse.builder()
                .totalCapturedRevenue(transactionRepository.sumCapturedAmount())
                .transactionCountByStatus(counts)
                .build();
    }
}
