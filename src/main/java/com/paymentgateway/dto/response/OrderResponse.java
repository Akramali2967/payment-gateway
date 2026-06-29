package com.paymentgateway.dto.response;

import com.paymentgateway.entity.Order;
import com.paymentgateway.enums.OrderStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Never expose the Order entity directly: it carries the full Merchant association and JPA proxies that don't belong in an HTTP response. */
@Getter
@Builder
@AllArgsConstructor
public class OrderResponse {
    private UUID id;
    private BigDecimal amount;
    private String currency;
    private OrderStatus status;
    private String receiptId;
    private Instant createdAt;

    public static OrderResponse from(Order order) {
        return OrderResponse.builder()
                .id(order.getId())
                .amount(order.getAmount())
                .currency(order.getCurrency())
                .status(order.getStatus())
                .receiptId(order.getReceiptId())
                .createdAt(order.getCreatedAt())
                .build();
    }
}
