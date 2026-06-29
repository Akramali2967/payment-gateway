package com.paymentgateway.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class FailPaymentRequest {

    @NotBlank
    private String reason;
}
