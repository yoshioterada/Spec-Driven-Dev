package com.skishop.platform.authentication.controller;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.skishop.platform.authentication.identity.provider.AuthProviderType;
import com.skishop.platform.authentication.jwks.IdentityProviderUnavailableException;
import com.skishop.platform.authentication.jwks.JwksService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(JwksController.class)
@AutoConfigureMockMvc(addFilters = false)
class JwksControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwksService jwksService;

    @Test
    void shouldReturnJwksPayload() throws Exception {
        String jwks = "{\"keys\":[]}";
        given(jwksService.fetchJwks()).willReturn(jwks);

        mockMvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(content().json(jwks));
    }

    @Test
    void shouldReturnProblemDetailWhenProviderUnavailable() throws Exception {
        given(jwksService.fetchJwks())
                .willThrow(new IdentityProviderUnavailableException(AuthProviderType.AZURE_ENTRA_ID,
                        "Unable to fetch JWKS", new RuntimeException("timeout")));

        mockMvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("/problems/jwks-unavailable"))
                .andExpect(jsonPath("$.provider").value("azureEntraID"))
                .andExpect(jsonPath("$.title").value("JWKS metadata temporarily unavailable"));
    }

    @TestConfiguration
    static class MockConfig {
        @Bean
        JwksService jwksService() {
            return Mockito.mock(JwksService.class);
        }
    }
}
