package com.skishop.platform.usermanagement.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.domain.model.ProfileDeletionRequest;
import com.skishop.platform.usermanagement.domain.model.ProfileDeletionStatus;
import com.skishop.platform.usermanagement.domain.repository.ProfileDeletionRequestRepository;
import com.skishop.platform.usermanagement.dto.DeleteProfileRequest;
import com.skishop.platform.usermanagement.dto.UserProfileRequest;
import com.skishop.platform.usermanagement.support.AbstractIntegrationTest;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
class UserProfileDeletionIT extends AbstractIntegrationTest {

    private static final String BASE_URL = "/api/v1/users";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ProfileDeletionRequestRepository deletionRequestRepository;

    @Test
    void deleteProfile_createsDeletionRequestAndIsIdempotent() throws Exception {
        UserProfileRequest createRequest = new UserProfileRequest(
                "Delete",
                "Candidate",
                "delete.candidate@example.com",
                Locale.US.toLanguageTag(),
                false);

        MvcResult createResult = mockMvc.perform(post(BASE_URL)
                        .header("Idempotency-Key", "create-delete-profile")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(createRequest)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode response = objectMapper.readTree(createResult.getResponse().getContentAsByteArray());
        String profileId = response.get("userId").asText();

        DeleteProfileRequest deleteRequest = new DeleteProfileRequest("privacy-agent", "customer request");

        mockMvc.perform(delete(BASE_URL + "/" + profileId)
                        .header("Idempotency-Key", "delete-profile-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(deleteRequest)))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Deletion-Request-Queued", "true"))
                .andExpect(header().string("X-Data-Stale", "false"));

        List<ProfileDeletionRequest> pending = deletionRequestRepository
                .findByStatusOrderByRequestedAtAsc(ProfileDeletionStatus.REQUESTED, PageRequest.of(0, 10));
        assertThat(pending)
                .extracting(ProfileDeletionRequest::getProfile)
                .extracting(profile -> profile.getId())
                .contains(profileId);

        // Replay should be idempotent and not create additional requests
        mockMvc.perform(delete(BASE_URL + "/" + profileId)
                        .header("Idempotency-Key", "delete-profile-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(deleteRequest)))
                .andExpect(status().isAccepted())
                .andExpect(header().string("X-Data-Stale", "false"));

        List<ProfileDeletionRequest> afterReplay = deletionRequestRepository
                .findByStatusOrderByRequestedAtAsc(ProfileDeletionStatus.REQUESTED, PageRequest.of(0, 10));
        assertThat(afterReplay).hasSize(1);
    }
}
