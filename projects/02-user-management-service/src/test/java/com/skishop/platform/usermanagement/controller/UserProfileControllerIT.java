package com.skishop.platform.usermanagement.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.dto.UserProfileRequest;
import com.skishop.platform.usermanagement.dto.UserProfileResponse;
import com.skishop.platform.usermanagement.support.AbstractIntegrationTest;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
class UserProfileControllerIT extends AbstractIntegrationTest {

    private static final String BASE_URL = "/api/v1/users";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void createProfile_ReturnsCreatedResource() throws Exception {
        UserProfileRequest request = new UserProfileRequest("Mika", "Tanaka", "mika.tanaka@example.com", "ja-JP", true);

        MvcResult result = mockMvc.perform(post(BASE_URL)
                        .header("Idempotency-Key", "idem-key-create-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andExpect(header().string("Location", startsWith(BASE_URL + "/")))
                .andExpect(header().string("ETag", startsWith("W/\"")))
                .andExpect(header().string("X-Data-Stale", "false"))
                .andReturn();

        UserProfileResponse response = deserialize(result, UserProfileResponse.class);

        assertThat(response.userId()).isNotBlank();
        assertThat(response.firstName()).isEqualTo("Mika");
        assertThat(response.locale()).isEqualTo("ja-JP");
        assertThat(response.version()).isZero();
        assertThat(response.lastAuthenticatedAt()).isNull();
        assertThat(response.fromCache()).isFalse();
    }

    @Test
    void createProfile_ReplaysOnDuplicateIdempotencyKey() throws Exception {
        UserProfileRequest request = new UserProfileRequest("Noel", "Summit", "noel.summit@example.com", "en-US", false);
        String payload = objectMapper.writeValueAsString(request);

        MvcResult first = mockMvc.perform(post(BASE_URL)
                        .header("Idempotency-Key", "idem-key-dup-1")
                        .contentType(APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andReturn();

        UserProfileResponse firstResponse = deserialize(first, UserProfileResponse.class);

        MvcResult replay = mockMvc.perform(post(BASE_URL)
                        .header("Idempotency-Key", "idem-key-dup-1")
                        .contentType(APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(header().string("X-Data-Stale", "false"))
                .andReturn();

        UserProfileResponse replayedResponse = deserialize(replay, UserProfileResponse.class);

        assertThat(replayedResponse.userId()).isEqualTo(firstResponse.userId());
        assertThat(replayedResponse.version()).isEqualTo(firstResponse.version());
        assertThat(replayedResponse.fromCache()).isFalse();
    }

    @Test
    void createProfile_WithoutIdempotencyKeyReturnsValidationError() throws Exception {
        UserProfileRequest request = buildRequest("Ava", "Cascade", "ava.cascade@example.com", "en-GB", true);

        mockMvc.perform(post(BASE_URL)
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://skishop.com/problems/validation-error"))
                .andExpect(jsonPath("$.title").value("Missing Idempotency Header"))
                .andExpect(jsonPath("$.detail").value("Idempotency-Key header is required for this operation."));
    }

    @Test
    void createProfile_WithDuplicateEmailReturnsConflict() throws Exception {
        UserProfileRequest request = buildRequest("Eleanor", "Frost", "eleanor.frost@example.com", "en-US", false);
        String payload = objectMapper.writeValueAsString(request);

        mockMvc.perform(post(BASE_URL)
                        .header("Idempotency-Key", "idem-email-1")
                        .contentType(APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated());

        mockMvc.perform(post(BASE_URL)
                        .header("Idempotency-Key", "idem-email-2")
                        .contentType(APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://skishop.com/problems/profile-conflict"))
                .andExpect(jsonPath("$.profileId").exists());
    }

    @Test
    void updateProfile_WithMatchingEtagReturnsUpdatedResource() throws Exception {
        UserProfileRequest createRequest = buildRequest("Kai", "Everest", "kai.everest@example.com", "en-US", true);
        MvcResult createResult = mockMvc.perform(post(BASE_URL)
                        .header("Idempotency-Key", "idem-update-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andReturn();

        UserProfileResponse created = deserialize(createResult, UserProfileResponse.class);
        String userId = created.userId();
        String etag = createResult.getResponse().getHeader("ETag");

        UserProfileRequest updateRequest = buildRequest("Kai", "Everest", "kai.updated@example.com", "fr-CA", false);

        MvcResult updateResult = mockMvc.perform(put(BASE_URL + "/" + userId)
                        .header("If-Match", etag)
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "W/\"1\""))
                .andExpect(header().string("X-Data-Stale", "false"))
                .andReturn();

        UserProfileResponse updated = deserialize(updateResult, UserProfileResponse.class);

        assertThat(updated.version()).isEqualTo(1L);
        assertThat(updated.email()).isEqualTo("kai.updated@example.com");
        assertThat(updated.locale()).isEqualTo("fr-CA");
        assertThat(updated.marketingOptIn()).isFalse();
        assertThat(updated.fromCache()).isFalse();
    }

    @Test
    void updateProfile_WithoutIfMatchHeaderReturnsPreconditionRequired() throws Exception {
        UserProfileRequest createRequest = buildRequest("Sia", "Summit", "sia.summit@example.com", "en-US", true);
        MvcResult createResult = mockMvc.perform(post(BASE_URL)
                        .header("Idempotency-Key", "idem-update-2")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andReturn();

        UserProfileResponse created = deserialize(createResult, UserProfileResponse.class);

        UserProfileRequest updateRequest = buildRequest("Sia", "Summit", "sia.summit@example.com", "en-US", true);

        mockMvc.perform(put(BASE_URL + "/" + created.userId())
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.title").value("Missing If-Match Header"));
    }

    @Test
    void updateProfile_WithWrongEtagReturnsPreconditionFailed() throws Exception {
        UserProfileRequest createRequest = buildRequest("Lara", "Ridge", "lara.ridge@example.com", "en-US", true);
        MvcResult createResult = mockMvc.perform(post(BASE_URL)
                        .header("Idempotency-Key", "idem-update-3")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andReturn();

        UserProfileResponse created = deserialize(createResult, UserProfileResponse.class);

        UserProfileRequest updateRequest = buildRequest("Lara", "Ridge", "lara.ridge@example.com", "en-US", true);

        mockMvc.perform(put(BASE_URL + "/" + created.userId())
                        .header("If-Match", "\"999\"")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.title").value("ETag Mismatch"))
                .andExpect(jsonPath("$.type").value("https://skishop.com/problems/precondition-required"));
    }

    @Test
    void getProfile_NotFoundReturnsProblemJson() throws Exception {
        mockMvc.perform(get(BASE_URL + "/" + "non-existent-id"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://skishop.com/problems/profile-not-found"));
    }

    private UserProfileRequest buildRequest(String firstName, String lastName, String email, String locale, boolean marketingOptIn) {
        return new UserProfileRequest(firstName, lastName, email.toLowerCase(Locale.ROOT), locale, marketingOptIn);
    }

    private <T> T deserialize(MvcResult result, Class<T> type) throws Exception {
        return objectMapper.readValue(result.getResponse().getContentAsByteArray(), type);
    }
}
