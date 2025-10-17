package com.skishop.platform.aiadvise.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.aiadvise.config.TestContainersConfiguration;
import com.skishop.platform.aiadvise.config.TestSecurityConfiguration;
import com.skishop.platform.aiadvise.dto.CheckoutRecommendRequest;
import com.skishop.platform.aiadvise.dto.RecommendationResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({TestContainersConfiguration.class, TestSecurityConfiguration.class})
class RecommendationResourceIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void shouldGenerateCheckoutRecommendations() throws Exception {
        // Given
        CheckoutRecommendRequest request = new CheckoutRecommendRequest(
            "cart-123",
            List.of("SKU-001", "SKU-002"),
            "web",
            "en_US",
            Map.of("FEAT_RECO_ENABLED", true),
            "customer-hash-456"
        );

        // When & Then
        MvcResult result = mockMvc.perform(post("/api/v1/recommendations/checkout")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.recommendationId").exists())
            .andExpect(jsonPath("$.recommendations").isArray())
            .andExpect(jsonPath("$.confidence").isNumber())
            .andExpect(jsonPath("$.fallbackUsed").value(true))
            .andReturn();

        String responseBody = result.getResponse().getContentAsString();
        RecommendationResponse response = objectMapper.readValue(
            responseBody, 
            RecommendationResponse.class
        );

        assertThat(response.recommendations()).isNotEmpty();
        assertThat(response.confidence()).isPositive();
        assertThat(response.fallbackUsed()).isTrue();
    }

    @Test
    void shouldRespectIdempotencyKey() throws Exception {
        // Given
        CheckoutRecommendRequest request = new CheckoutRecommendRequest(
            "cart-456",
            List.of("SKU-003"),
            "mobile",
            "en_US",
            Map.of(),
            "customer-hash-789"
        );
        String idempotencyKey = "test-idempotency-key-123";

        // When - First request
        MvcResult firstResult = mockMvc.perform(post("/api/v1/recommendations/checkout")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andReturn();

        String firstResponse = firstResult.getResponse().getContentAsString();
        RecommendationResponse first = objectMapper.readValue(
            firstResponse, 
            RecommendationResponse.class
        );

        // When - Second request with same idempotency key
        MvcResult secondResult = mockMvc.perform(post("/api/v1/recommendations/checkout")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isOk())
            .andReturn();

        String secondResponse = secondResult.getResponse().getContentAsString();
        RecommendationResponse second = objectMapper.readValue(
            secondResponse, 
            RecommendationResponse.class
        );

        // Then - Should return same recommendation ID
        assertThat(second.recommendationId()).isEqualTo(first.recommendationId());
    }

    @Test
    void shouldHandleAnonymousUser() throws Exception {
        // Given
        CheckoutRecommendRequest request = new CheckoutRecommendRequest(
            "cart-anonymous",
            List.of("SKU-999"),
            "web",
            "en_US",
            Map.of(),
            null // Anonymous user
        );

        // When & Then
        mockMvc.perform(post("/api/v1/recommendations/checkout")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.recommendationId").exists())
            .andExpect(jsonPath("$.recommendations").isArray());
    }
}
