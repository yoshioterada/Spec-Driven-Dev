package com.skishop.platform.usermanagement.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.dto.UserPreferenceDeleteRequest;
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
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
class UserPreferenceControllerIT extends AbstractIntegrationTest {

    private static final String BASE_URL = "/api/v1/users";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String profileId;

    @BeforeEach
    void setupProfile() throws Exception {
        UserProfileRequest request = new UserProfileRequest(
                "Jane",
                "Doe",
                "jane.preference@example.com",
                Locale.US.toLanguageTag(),
                true);

        MvcResult result = mockMvc.perform(post(BASE_URL)
                        .header("Idempotency-Key", "create-preference-profile")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode response = objectMapper.readTree(result.getResponse().getContentAsByteArray());
        profileId = response.get("userId").asText();
    }

    @Test
    void upsertAndDeletePreference_flowSucceeds() throws Exception {
        UserPreferenceUpdateRequest upsertRequest = new UserPreferenceUpdateRequest(
                "subscribed",
                "profile-api",
                "qa-operator",
                null);

        mockMvc.perform(put(BASE_URL + "/" + profileId + "/preferences/MARKETING_EMAIL")
                        .header("Idempotency-Key", "pref-upsert-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(upsertRequest)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "false"));

        // Replay should return 200 with replay header
        mockMvc.perform(put(BASE_URL + "/" + profileId + "/preferences/MARKETING_EMAIL")
                        .header("Idempotency-Key", "pref-upsert-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(upsertRequest)))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "true"));

        MvcResult listResult = mockMvc.perform(get(BASE_URL + "/" + profileId + "/preferences"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode list = objectMapper.readTree(listResult.getResponse().getContentAsByteArray());
        assertThat(list.get("preferences")).isNotNull();
        assertThat(list.get("preferences").isArray()).isTrue();
        assertThat(list.get("preferences")).hasSize(1);
        assertThat(list.get("preferences").get(0).get("preferenceKey").asText()).isEqualTo("MARKETING_EMAIL");

        UserPreferenceDeleteRequest deleteRequest = new UserPreferenceDeleteRequest("qa-operator", "profile-api");

        mockMvc.perform(delete(BASE_URL + "/" + profileId + "/preferences/MARKETING_EMAIL")
                        .header("Idempotency-Key", "pref-delete-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(deleteRequest)))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Idempotency-Key", "pref-delete-1"))
                .andExpect(header().string("Idempotency-Replayed", "false"));

        mockMvc.perform(delete(BASE_URL + "/" + profileId + "/preferences/MARKETING_EMAIL")
                        .header("Idempotency-Key", "pref-delete-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(deleteRequest)))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Key", "pref-delete-1"))
                .andExpect(header().string("Idempotency-Replayed", "true"));

        MvcResult listAfterDelete = mockMvc.perform(get(BASE_URL + "/" + profileId + "/preferences"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode after = objectMapper.readTree(listAfterDelete.getResponse().getContentAsByteArray());
        assertThat(after.get("preferences").isEmpty()).isTrue();
    }

}
