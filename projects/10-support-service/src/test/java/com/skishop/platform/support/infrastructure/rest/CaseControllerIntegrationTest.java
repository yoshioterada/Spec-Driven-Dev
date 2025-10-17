package com.skishop.platform.support.infrastructure.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.support.application.dto.CaseResponse;
import com.skishop.platform.support.config.TestSecurityConfig;
import com.skishop.platform.support.domain.repository.SupportCaseRepository;
import com.skishop.platform.support.domain.valueobject.Severity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration test for the Support Case REST API.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestSecurityConfig.class)
class CaseControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SupportCaseRepository caseRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void shouldCreateCase() throws Exception {
        String requestBody = """
            {
                "userHash": "test-user-hash",
                "category": "delivery-issue",
                "severity": "HIGH",
                "summary": "Package not delivered",
                "description": "My ski equipment order has not arrived"
            }
            """;

        mockMvc.perform(post("/api/v1/support/cases")
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.caseId", notNullValue()))
            .andExpect(jsonPath("$.userHash", is("test-user-hash")))
            .andExpect(jsonPath("$.category", is("delivery-issue")))
            .andExpect(jsonPath("$.severity", is("HIGH")))
            .andExpect(jsonPath("$.status", is("OPEN")))
            .andExpect(jsonPath("$.summary", is("Package not delivered")))
            .andExpect(jsonPath("$.responseDueAt", notNullValue()))
            .andExpect(jsonPath("$.resolutionDueAt", notNullValue()));
    }

    @Test
    void shouldGetCaseById() throws Exception {
        // First create a case
        String requestBody = """
            {
                "userHash": "test-user-hash",
                "category": "product-defect",
                "severity": "MEDIUM",
                "summary": "Ski boot issue",
                "description": "The boot sizing is incorrect"
            }
            """;

        MvcResult createResult = mockMvc.perform(post("/api/v1/support/cases")
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
            .andExpect(status().isCreated())
            .andReturn();

        CaseResponse createdCase = objectMapper.readValue(
            createResult.getResponse().getContentAsString(),
            CaseResponse.class
        );
        String caseId = createdCase.caseId();

        // Then retrieve it
        mockMvc.perform(get("/api/v1/support/cases/" + caseId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.caseId", is(caseId)))
            .andExpect(jsonPath("$.userHash", is("test-user-hash")))
            .andExpect(jsonPath("$.category", is("product-defect")))
            .andExpect(jsonPath("$.severity", is("MEDIUM")));
    }

    @Test
    void shouldListCases() throws Exception {
        mockMvc.perform(get("/api/v1/support/cases")
                .param("status", "OPEN")
                .param("page", "0")
                .param("size", "10"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content", isA(java.util.List.class)))
            .andExpect(jsonPath("$.pageable", notNullValue()));
    }

    @Test
    void shouldAddNoteToCase() throws Exception {
        // First create a case
        String createRequest = """
            {
                "userHash": "test-user-hash",
                "category": "inquiry",
                "severity": "LOW",
                "summary": "Question about product",
                "description": "Need more information"
            }
            """;

        MvcResult createResult = mockMvc.perform(post("/api/v1/support/cases")
                .contentType(MediaType.APPLICATION_JSON)
                .content(createRequest))
            .andExpect(status().isCreated())
            .andReturn();

        CaseResponse createdCase = objectMapper.readValue(
            createResult.getResponse().getContentAsString(),
            CaseResponse.class
        );
        String caseId = createdCase.caseId();

        // Add a note
        String noteRequest = """
            {
                "authorHash": "agent-hash",
                "visibility": "CUSTOMER",
                "content": "Thank you for your inquiry. We will respond shortly."
            }
            """;

        mockMvc.perform(post("/api/v1/support/cases/" + caseId + "/notes")
                .contentType(MediaType.APPLICATION_JSON)
                .content(noteRequest))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.notes", hasSize(greaterThan(0))));
    }

    @Test
    void shouldValidateRequiredFields() throws Exception {
        String invalidRequest = """
            {
                "category": "test",
                "summary": "test"
            }
            """;

        mockMvc.perform(post("/api/v1/support/cases")
                .contentType(MediaType.APPLICATION_JSON)
                .content(invalidRequest))
            .andExpect(status().isBadRequest());
    }
}
