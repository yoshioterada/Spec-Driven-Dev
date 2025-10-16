package com.skishop.platform.usermanagement.controller;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.dto.UserPreferenceUpdateRequest;
import com.skishop.platform.usermanagement.dto.UserProfileRequest;
import com.skishop.platform.usermanagement.support.AbstractIntegrationTest;
import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "preferences.rate-limiter.enabled=true",
        "preferences.rate-limiter.limit=2",
        "preferences.rate-limiter.window=PT1M",
        "preferences.rate-limiter.retry-after=PT5S"
})
@AutoConfigureMockMvc(addFilters = false)
class UserPreferenceRateLimitIT extends AbstractIntegrationTest {

    private static final String BASE_URL = "/api/v1/users";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String profileId;

    @BeforeEach
    void createProfile() throws Exception {
        UserProfileRequest request = new UserProfileRequest(
                "Rate",
                "Limited",
                "rate.limit@example.com",
                Locale.US.toLanguageTag(),
                true);

        String response = mockMvc.perform(post(BASE_URL)
                        .header("Idempotency-Key", "rate-limit-profile")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        profileId = objectMapper.readTree(response).get("userId").asText();
    }

    @Test
    void exceedingRateLimitReturnsTooManyRequests() throws Exception {
        UserPreferenceUpdateRequest first = new UserPreferenceUpdateRequest(
                "subscribed-1",
                "api-test",
                "qa",
                null);

        mockMvc.perform(put(BASE_URL + "/" + profileId + "/preferences/MARKETING_EMAIL")
                        .header("Idempotency-Key", "rate-limit-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(first)))
                .andExpect(status().isCreated());

        UserPreferenceUpdateRequest second = new UserPreferenceUpdateRequest(
                "subscribed-2",
                "api-test",
                "qa",
                null);

        mockMvc.perform(put(BASE_URL + "/" + profileId + "/preferences/MARKETING_EMAIL")
                        .header("Idempotency-Key", "rate-limit-2")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(second)))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "false"));

        UserPreferenceUpdateRequest third = new UserPreferenceUpdateRequest(
                "subscribed-3",
                "api-test",
                "qa",
                null);

        mockMvc.perform(put(BASE_URL + "/" + profileId + "/preferences/MARKETING_EMAIL")
                        .header("Idempotency-Key", "rate-limit-3")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(third)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "5"));
    }
}
