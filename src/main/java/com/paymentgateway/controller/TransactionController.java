package com.paymentgateway.controller;

import com.paymentgateway.dto.request.FailPaymentRequest;
import com.paymentgateway.dto.request.InitiatePaymentRequest;
import com.paymentgateway.dto.response.TransactionResponse;
import com.paymentgateway.security.CurrentMerchantResolver;
import com.paymentgateway.service.TransactionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/transactions")
@RequiredArgsConstructor
public class TransactionController {

    private final TransactionService transactionService;
    private final CurrentMerchantResolver currentMerchantResolver;

    @PostMapping("/initiate")
    public ResponseEntity<TransactionResponse> initiate(@Valid @RequestBody InitiatePaymentRequest request) {
        var merchant = currentMerchantResolver.resolve();
        return ResponseEntity.ok(transactionService.initiatePayment(merchant, request.getOrderId()));
    }

    @PostMapping("/{transactionId}/capture")
    public ResponseEntity<TransactionResponse> capture(@PathVariable UUID transactionId) {
        var merchant = currentMerchantResolver.resolve();
        return ResponseEntity.ok(transactionService.capturePayment(merchant, transactionId));
    }

    @PostMapping("/{transactionId}/fail")
    public ResponseEntity<TransactionResponse> fail(
            @PathVariable UUID transactionId,
            @Valid @RequestBody FailPaymentRequest request) {
        var merchant = currentMerchantResolver.resolve();
        return ResponseEntity.ok(transactionService.failPayment(merchant, transactionId, request.getReason()));
    }

    @PostMapping("/{transactionId}/refund")
    public ResponseEntity<TransactionResponse> refund(@PathVariable UUID transactionId) {
        var merchant = currentMerchantResolver.resolve();
        return ResponseEntity.ok(transactionService.refundPayment(merchant, transactionId));
    }
}
