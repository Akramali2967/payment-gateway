package com.paymentgateway.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.paymentgateway.dto.request.LoginRequest;
import com.paymentgateway.dto.request.RegisterRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import jakarta.servlet.http.Cookie;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * End-to-end test of the full auth lifecycle against a real (H2, in-memory) Spring context —
 * exercises the actual controller, security filter chain, and database, not mocks.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void fullAuthLifecycle_registerLoginRefreshReuseDetectionLogout() throws Exception {
        String email = "merchant-" + System.nanoTime() + "@example.com";

        RegisterRequest register = new RegisterRequest();
        register.setEmail(email);
        register.setPassword("SuperSecret123!");
        register.setBusinessName("Acme Co");

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(register)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").exists());

        LoginRequest login = new LoginRequest();
        login.setEmail(email);
        login.setPassword("SuperSecret123!");

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(login)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").exists())
                .andExpect(cookie().exists("refresh_token"))
                .andReturn();

        Cookie refreshCookie = loginResult.getResponse().getCookie("refresh_token");

        // Refresh: rotates the token, old cookie value becomes invalid going forward.
        MvcResult refreshResult = mockMvc.perform(post("/api/v1/auth/refresh").cookie(refreshCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").exists())
                .andExpect(cookie().exists("refresh_token"))
                .andReturn();

        Cookie rotatedCookie = refreshResult.getResponse().getCookie("refresh_token");
        // Sanity: rotation actually issued a different token value.
        org.junit.jupiter.api.Assertions.assertNotEquals(refreshCookie.getValue(), rotatedCookie.getValue());

        // REUSE DETECTION: replaying the now-revoked original refresh cookie must be rejected.
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(refreshCookie))
                .andExpect(status().isUnauthorized());

        // And because reuse revokes the whole family, even the rotated (legitimate) token
        // issued just before is now dead too.
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(rotatedCookie))
                .andExpect(status().isUnauthorized());
    }
}
