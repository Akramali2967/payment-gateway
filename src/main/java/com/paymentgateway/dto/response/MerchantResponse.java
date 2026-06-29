package com.paymentgateway.dto.response;

import com.paymentgateway.entity.Merchant;
import com.paymentgateway.enums.Plan;
import com.paymentgateway.enums.Role;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

import java.util.UUID;

@Getter
@Builder
@AllArgsConstructor
public class MerchantResponse {
    private UUID id;
    private String email;
    private String businessName;
    private Role role;
    private Plan plan;
    private boolean active;

    public static MerchantResponse from(Merchant m) {
        return MerchantResponse.builder()
                .id(m.getId())
                .email(m.getEmail())
                .businessName(m.getBusinessName())
                .role(m.getRole())
                .plan(m.getPlan())
                .active(m.isActive())
                .build();
    }
}
