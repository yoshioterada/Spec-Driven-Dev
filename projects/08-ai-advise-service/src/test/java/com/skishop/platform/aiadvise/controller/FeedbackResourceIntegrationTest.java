package com.skishop.platform.aiadvise.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.aiadvise.config.TestContainersConfiguration;
import com.skishop.platform.aiadvise.config.TestSecurityConfiguration;
import com.skishop.platform.aiadvise.domain.RecommendationProfile;
import com.skishop.platform.aiadvise.domain.RecommendationResult;
import com.skishop.platform.aiadvise.dto.FeedbackAcknowledgement;
import com.skishop.platform.aiadvise.dto.FeedbackRequest;
import com.skishop.platform.aiadvise.repository.RecommendationProfileRepository;
import com.skishop.platform.aiadvise.repository.RecommendationResultRepository;
import org.junit.jupiter.api.BeforeEach;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({TestContainersConfiguration.class, TestSecurityConfiguration.class})
class FeedbackResourceIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RecommendationProfileRepository profileRepository;

    @Autowired
    private RecommendationResultRepository resultRepository;

    private String testRecommendationId;
    private String testCustomerHash;

    @BeforeEach
    void setup() {
        // Clean up any existing test data
        profileRepository.findByCustomerHash("test-customer-hash")
            .ifPresent(profile -> profileRepository.delete(profile));
        
        // Create test profile and recommendation
        testCustomerHash = "test-customer-hash";
        RecommendationProfile profile = new RecommendationProfile(testCustomerHash);
        profile.updatePreferenceWeight("SKI", 5.0);
        profileRepository.save(profile);

        RecommendationResult result = new RecommendationResult(
            profile.getId(),
            List.of("SKU-SKI-001", "SKU-BOOT-002"),
            0.85
        );
        result.addJustificationCode("FALLBACK");
        resultRepository.save(result);
        
        testRecommendationId = result.getId();
    }

    @Test
    void shouldSubmitPositiveFeedback() throws Exception {
        // Given
        FeedbackRequest request = new FeedbackRequest(
            testRecommendationId,
            "POSITIVE",
            "Great recommendations, very helpful!",
            "web"
        );

        // When & Then
        MvcResult result = mockMvc.perform(post("/api/v1/recommendations/feedback")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Customer-Hash", testCustomerHash)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.feedbackId").exists())
            .andExpect(jsonPath("$.status").value("RECEIVED"))
            .andExpect(jsonPath("$.followUpToken").exists())
            .andReturn();

        String responseBody = result.getResponse().getContentAsString();
        FeedbackAcknowledgement response = objectMapper.readValue(
            responseBody, 
            FeedbackAcknowledgement.class
        );

        assertThat(response.feedbackId()).isNotNull();
        assertThat(response.status()).isEqualTo("RECEIVED");
    }

    @Test
    void shouldSubmitNegativeFeedback() throws Exception {
        // Given
        FeedbackRequest request = new FeedbackRequest(
            testRecommendationId,
            "NEGATIVE",
            "These recommendations were completely wrong for my needs",
            "mobile"
        );

        // When & Then
        mockMvc.perform(post("/api/v1/recommendations/feedback")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Customer-Hash", testCustomerHash)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.feedbackId").exists())
            .andExpect(jsonPath("$.status").value("RECEIVED"));
    }

    @Test
    void shouldGetProfileSnapshot() throws Exception {
        // When & Then
        mockMvc.perform(get("/api/v1/recommendations/profiles/" + testCustomerHash))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.profileId").exists())
            .andExpect(jsonPath("$.customerHashPrefix").exists())
            .andExpect(jsonPath("$.tier").exists())
            .andExpect(jsonPath("$.preferenceWeights").exists());
    }

    @Test
    void shouldReturnNotFoundForNonExistentProfile() throws Exception {
        // When & Then
        mockMvc.perform(get("/api/v1/recommendations/profiles/non-existent-hash"))
            .andExpect(status().isNotFound());
    }
}
