package com.paymentgateway.controller;

import com.paymentgateway.dto.response.AnalyticsResponse;
import com.paymentgateway.dto.response.MerchantResponse;
import com.paymentgateway.service.AdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Every endpoint here requires ADMIN — enforced at the method level so the rule travels with the code, not just the route table. */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private final AdminService adminService;

    @GetMapping("/merchants")
    public ResponseEntity<List<MerchantResponse>> listMerchants() {
        return ResponseEntity.ok(adminService.listMerchants());
    }

    @PostMapping("/merchants/{merchantId}/suspend")
    public ResponseEntity<MerchantResponse> suspend(@PathVariable UUID merchantId) {
        return ResponseEntity.ok(adminService.setMerchantActive(merchantId, false));
    }

    @PostMapping("/merchants/{merchantId}/unsuspend")
    public ResponseEntity<MerchantResponse> unsuspend(@PathVariable UUID merchantId) {
        return ResponseEntity.ok(adminService.setMerchantActive(merchantId, true));
    }

    @GetMapping("/analytics")
    public ResponseEntity<AnalyticsResponse> analytics() {
        return ResponseEntity.ok(adminService.getAnalytics());
    }
}
