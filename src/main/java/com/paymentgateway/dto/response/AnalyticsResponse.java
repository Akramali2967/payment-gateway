package com.paymentgateway.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.util.Map;

@Getter
@Builder
@AllArgsConstructor
public class AnalyticsResponse {
    private BigDecimal totalCapturedRevenue;
    private Map<String, Long> transactionCountByStatus;
}
