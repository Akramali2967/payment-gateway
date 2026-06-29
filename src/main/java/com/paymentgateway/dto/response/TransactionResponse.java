package com.paymentgateway.dto.response;

import com.paymentgateway.entity.Transaction;
import com.paymentgateway.enums.TransactionStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Getter
@Builder
@AllArgsConstructor
public class TransactionResponse {
    private UUID id;
    private UUID orderId;
    private BigDecimal amount;
    private TransactionStatus status;
    private String failureReason;
    private Instant createdAt;

    public static TransactionResponse from(Transaction txn) {
        return TransactionResponse.builder()
                .id(txn.getId())
                .orderId(txn.getOrder().getId())
                .amount(txn.getAmount())
                .status(txn.getStatus())
                .failureReason(txn.getFailureReason())
                .createdAt(txn.getCreatedAt())
                .build();
    }
}
