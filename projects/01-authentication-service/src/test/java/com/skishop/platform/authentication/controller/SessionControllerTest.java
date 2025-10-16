package com.skishop.platform.authentication.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.authentication.application.AuthCommandService;
import com.skishop.platform.authentication.application.AuthQueryService;
import com.skishop.platform.authentication.config.FeatureFlagProperties;
import com.skishop.platform.authentication.dto.SessionCollection;
import com.skishop.platform.authentication.dto.SessionIntrospectRequest;
import com.skishop.platform.authentication.dto.SessionSummary;
import com.skishop.platform.authentication.dto.TokenResponse;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SessionController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(SessionControllerTest.TestDoubleConfig.class)
class SessionControllerTest {

    private static final String VALID_VERIFIER = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AuthCommandService authCommandService;

    @Autowired
    private AuthQueryService authQueryService;

    @Test
    void shouldReturnCreatedResponseWithTokens() throws Exception {
        when(authCommandService.createSession(any(), any(), any())).thenReturn(
                new TokenResponse("access-token", "refresh-token", "Bearer", 3600, "api://scope/.default",
                        "id-token", Instant.parse("2024-10-05T10:15:30Z")));

        String payload = objectMapper.writeValueAsString(new TestRequest("auth-code", VALID_VERIFIER,
                "https://app/callback"));

        mockMvc.perform(post("/api/v1/auth/sessions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "abc123")
                        .header("X-Device-Fingerprint", "fp-123")
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").value("access-token"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.refreshToken").value("refresh-token"));
    }

    @Test
    void shouldReturnCurrentSessionsForAuthenticatedUser() throws Exception {
    Instant issuedAt = Instant.parse("2024-10-05T10:15:30Z");
    Instant expiresAt = issuedAt.plusSeconds(600);
    when(authQueryService.currentSessions("user-123"))
        .thenReturn(new SessionCollection(List.of(
            new SessionSummary("01HAR3VQKT3W2X9B6AJ2N4PZ1Q", "device-hash", issuedAt, expiresAt)),
            null));

    mockMvc.perform(get("/api/v1/auth/sessions/self")
            .header("X-Authenticated-User", "user-123"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.sessions[0].sessionId").value("01HAR3VQKT3W2X9B6AJ2N4PZ1Q"));
    }

    @Test
    void shouldReturnBadRequestWhenAuthenticatedUserMissing() throws Exception {
    mockMvc.perform(get("/api/v1/auth/sessions/self"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Missing principal"));
    }

    @Test
    void shouldReturnIntrospectionPayload() throws Exception {
    when(authQueryService.introspect("token-value"))
        .thenReturn(new com.skishop.platform.authentication.dto.TokenIntrospectionResponse(
            true, "openid", "user-1", Instant.parse("2024-10-05T10:25:30Z").getEpochSecond()));

    String payload = objectMapper.writeValueAsString(new SessionIntrospectRequest("token-value"));

    mockMvc.perform(post("/api/v1/auth/sessions/introspect")
            .contentType(MediaType.APPLICATION_JSON)
            .content(payload))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.active").value(true))
        .andExpect(jsonPath("$.scope").value("openid"))
        .andExpect(jsonPath("$.sub").value("user-1"));
    }

    private record TestRequest(String code, String codeVerifier, String redirectUri) {
    }

    @TestConfiguration
    static class TestDoubleConfig {

        @Bean
        @Primary
        AuthCommandService authCommandService() {
            return mock(AuthCommandService.class);
        }

        @Bean
        @Primary
        AuthQueryService authQueryService() {
            return mock(AuthQueryService.class);
        }

        @Bean
        @Primary
        FeatureFlagProperties featureFlagProperties() {
            return new FeatureFlagProperties(true);
        }
    }
}
