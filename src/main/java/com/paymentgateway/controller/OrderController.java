package com.paymentgateway.controller;

import com.paymentgateway.dto.request.CreateOrderRequest;
import com.paymentgateway.dto.response.OrderResponse;
import com.paymentgateway.enums.OrderStatus;
import com.paymentgateway.security.CurrentMerchantResolver;
import com.paymentgateway.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Both MERCHANT and ADMIN can hit these; OrderService internally enforces that a MERCHANT only ever sees their own orders. */
@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final CurrentMerchantResolver currentMerchantResolver;

    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {
        var merchant = currentMerchantResolver.resolve();
        return ResponseEntity.ok(orderService.createOrder(merchant, idempotencyKey, request));
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<OrderResponse> getOrder(@PathVariable UUID orderId) {
        var merchant = currentMerchantResolver.resolve();
        return ResponseEntity.ok(orderService.getOrder(merchant, orderId));
    }

    @GetMapping
    public ResponseEntity<Page<OrderResponse>> listOrders(
            @RequestParam(required = false) OrderStatus status,
            Pageable pageable) {
        var merchant = currentMerchantResolver.resolve();
        return ResponseEntity.ok(orderService.listOrders(merchant, status, pageable));
    }
}
