package com.skishop.platform.usermanagement.security;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.skishop.platform.usermanagement.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class SecurityConfigurationIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void requestWithoutCredentials_isRejected() throws Exception {
        mockMvc.perform(get("/api/v1/users/01K6HDVQ6SCKA6B5VHBX182SGM").accept(APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void requestWithValidCredentials_allowsAccess() throws Exception {
        mockMvc.perform(get("/api/v1/users/01K6HDVQ6SCKA6B5VHBX182SGM")
                        .with(httpBasic("admin", "admin123!"))
                        .accept(APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }
}
