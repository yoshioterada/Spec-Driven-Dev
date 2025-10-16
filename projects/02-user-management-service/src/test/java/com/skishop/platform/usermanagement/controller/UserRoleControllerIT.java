package com.skishop.platform.usermanagement.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.domain.model.RoleType;
import com.skishop.platform.usermanagement.dto.RoleApprovalRequest;
import com.skishop.platform.usermanagement.dto.RoleGrantRequest;
import com.skishop.platform.usermanagement.dto.RoleRevokeRequest;
import com.skishop.platform.usermanagement.dto.UserProfileRequest;
import com.skishop.platform.usermanagement.support.AbstractIntegrationTest;
import java.time.OffsetDateTime;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
class UserRoleControllerIT extends AbstractIntegrationTest {

    private static final String BASE_URL = "/api/v1/users";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @AfterEach
    void clearFeatureFlags() {
        System.clearProperty("features.FEAT_USER_DUAL_APPROVAL_ROLE_GRANT");
    }

    @Test
    void grantRole_whenDualApprovalNotRequired_returnsCreated() throws Exception {
        String userId = createProfile("role.create@example.com");

        RoleGrantRequest request = new RoleGrantRequest(
                RoleType.STAFF,
                "automation-admin",
                "system",
                "Initial grant",
                null,
                null);

        mockMvc.perform(post(BASE_URL + "/" + userId + "/roles")
                        .header("Idempotency-Key", "grant-staff-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andExpect(header().string("X-Role-Approval-Required", "false"))
                .andExpect(header().string("Location", startsWith(BASE_URL + "/" + userId + "/roles/")))
                .andExpect(header().exists("X-Role-Granted-At"));
    }

    @Test
    void grantAndApproveRole_whenDualApprovalEnabled_returnsAcceptedThenNoContent() throws Exception {
        System.setProperty("features.FEAT_USER_DUAL_APPROVAL_ROLE_GRANT", "true");
        String userId = createProfile("role.approve@example.com");

        RoleGrantRequest request = new RoleGrantRequest(
                RoleType.ADMIN,
                "requester-1",
                "security",
                "Needs elevated access",
                OffsetDateTime.now().plusHours(2),
                null);

        MvcResult grantResult = mockMvc.perform(post(BASE_URL + "/" + userId + "/roles")
                        .header("Idempotency-Key", "grant-admin-1")
                        .header("X-Correlation-Id", "corr-admin-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andExpect(header().string("X-Role-Approval-Required", "true"))
                .andExpect(header().exists("X-Role-Approval-Expires-At"))
                .andReturn();

        String assignmentId = grantResult.getResponse().getHeader("X-Role-Assignment-Id");
        assertThat(assignmentId).isNotBlank();

        OffsetDateTime approvalTimestamp = OffsetDateTime.now().plusMinutes(5);

        RoleApprovalRequest approvalRequest = new RoleApprovalRequest(
                "approver-1",
                "security-lead",
                "ticket-123",
                approvalTimestamp);

        mockMvc.perform(post(BASE_URL + "/" + userId + "/roles/ADMIN/approve")
                        .header("Idempotency-Key", "approve-admin-1")
                        .header("X-Correlation-Id", "corr-admin-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(approvalRequest)))
                .andExpect(status().isNoContent())
                .andExpect(header().string("X-Role-Assignment-Id", equalTo(assignmentId)))
                .andExpect(header().string("Idempotency-Key", "approve-admin-1"))
                .andExpect(header().string("Idempotency-Replayed", "false"));
    }

    @Test
    void grantRole_whenForceApprovalRequested_enforcesDualApprovalWithoutFlag() throws Exception {
        String userId = createProfile("role.force.approval@example.com");

        RoleGrantRequest request = new RoleGrantRequest(
                RoleType.ADMIN,
                "audit-operator",
                "support",
                "Force approval for audit trail",
                OffsetDateTime.now().plusHours(4),
                true);

        mockMvc.perform(post(BASE_URL + "/" + userId + "/roles")
                        .header("Idempotency-Key", "grant-admin-force-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andExpect(header().string("X-Role-Approval-Required", "true"))
                .andExpect(header().exists("X-Role-Approval-Expires-At"));
    }

    @Test
    void revokeRole_returnsNoContent() throws Exception {
        String userId = createProfile("role.revoke@example.com");

        RoleGrantRequest grantRequest = new RoleGrantRequest(
                RoleType.STAFF,
                "automation-admin",
                "system",
                "Grant for temporary project",
                null,
                null);

        MvcResult grantResult = mockMvc.perform(post(BASE_URL + "/" + userId + "/roles")
                        .header("Idempotency-Key", "grant-revoke-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(grantRequest)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andReturn();

        String assignmentId = grantResult.getResponse().getHeader("X-Role-Assignment-Id");
        assertThat(assignmentId).isNotBlank();

        RoleRevokeRequest revokeRequest = new RoleRevokeRequest(
                "automation-admin",
                "system",
                "Project completed",
                null);

        mockMvc.perform(delete(BASE_URL + "/" + userId + "/roles/STAFF")
                        .header("Idempotency-Key", "revoke-staff-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(revokeRequest)))
                .andExpect(status().isNoContent())
                .andExpect(header().string("X-Role-Assignment-Id", equalTo(assignmentId)))
                .andExpect(header().string("Idempotency-Key", "revoke-staff-1"))
                .andExpect(header().string("Idempotency-Replayed", "false"));
    }

    @Test
    void grantRole_withSameIdempotencyKey_returnsOkOnReplay() throws Exception {
        String userId = createProfile("role.replay.grant@example.com");

        RoleGrantRequest request = new RoleGrantRequest(
                RoleType.STAFF,
                "automation-admin",
                "system",
                "Initial grant",
                null,
                null);

        MvcResult firstResponse = mockMvc.perform(post(BASE_URL + "/" + userId + "/roles")
                        .header("Idempotency-Key", "grant-replay-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isCreated())
                .andReturn();

        String assignmentId = firstResponse.getResponse().getHeader("X-Role-Assignment-Id");
        assertThat(assignmentId).isNotBlank();

        RoleGrantRequest replayRequest = new RoleGrantRequest(
                RoleType.STAFF,
                "automation-admin",
                "system",
                "Initial grant",
                null,
                null);

        mockMvc.perform(post(BASE_URL + "/" + userId + "/roles")
                        .header("Idempotency-Key", "grant-replay-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(replayRequest)))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Key", "grant-replay-1"))
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(header().string("X-Role-Assignment-Id", equalTo(assignmentId)));
    }

    @Test
    void approveRole_withSameIdempotencyKey_returnsOkOnReplay() throws Exception {
        System.setProperty("features.FEAT_USER_DUAL_APPROVAL_ROLE_GRANT", "true");
        String userId = createProfile("role.replay.approve@example.com");

        RoleGrantRequest grantRequest = new RoleGrantRequest(
                RoleType.ADMIN,
                "requester-1",
                "security",
                "Needs elevated access",
                OffsetDateTime.now().plusHours(2),
                null);

        MvcResult grantResult = mockMvc.perform(post(BASE_URL + "/" + userId + "/roles")
                        .header("Idempotency-Key", "grant-approve-replay-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(grantRequest)))
                .andExpect(status().isAccepted())
                .andReturn();

        String assignmentId = grantResult.getResponse().getHeader("X-Role-Assignment-Id");
        assertThat(assignmentId).isNotBlank();

        OffsetDateTime replayApprovalTimestamp = OffsetDateTime.now().plusMinutes(10);

        RoleApprovalRequest approvalRequest = new RoleApprovalRequest(
                "approver-1",
                "security-lead",
                "ticket-123",
                replayApprovalTimestamp);

        mockMvc.perform(post(BASE_URL + "/" + userId + "/roles/ADMIN/approve")
                        .header("Idempotency-Key", "approve-replay-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(approvalRequest)))
                .andExpect(status().isNoContent());

        RoleApprovalRequest replayApprovalRequest = new RoleApprovalRequest(
                "approver-1",
                "security-lead",
                "ticket-123",
                replayApprovalTimestamp);

        mockMvc.perform(post(BASE_URL + "/" + userId + "/roles/ADMIN/approve")
                        .header("Idempotency-Key", "approve-replay-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(replayApprovalRequest)))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Key", "approve-replay-1"))
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(header().string("X-Role-Assignment-Id", equalTo(assignmentId)));
    }

    @Test
    void revokeRole_withSameIdempotencyKey_returnsOkOnReplay() throws Exception {
        String userId = createProfile("role.replay.revoke@example.com");

        RoleGrantRequest grantRequest = new RoleGrantRequest(
                RoleType.STAFF,
                "automation-admin",
                "system",
                "Grant for temporary project",
                null,
                null);

        MvcResult grantResult = mockMvc.perform(post(BASE_URL + "/" + userId + "/roles")
                        .header("Idempotency-Key", "grant-revoke-replay-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(grantRequest)))
                .andExpect(status().isCreated())
                .andReturn();

        String assignmentId = grantResult.getResponse().getHeader("X-Role-Assignment-Id");
        assertThat(assignmentId).isNotBlank();

        RoleRevokeRequest revokeRequest = new RoleRevokeRequest(
                "automation-admin",
                "system",
                "Project completed",
                null);

        mockMvc.perform(delete(BASE_URL + "/" + userId + "/roles/STAFF")
                        .header("Idempotency-Key", "revoke-replay-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(revokeRequest)))
                .andExpect(status().isNoContent());

        RoleRevokeRequest replayRevokeRequest = new RoleRevokeRequest(
                "automation-admin",
                "system",
                "Project completed",
                null);

        mockMvc.perform(delete(BASE_URL + "/" + userId + "/roles/STAFF")
                        .header("Idempotency-Key", "revoke-replay-1")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(replayRevokeRequest)))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Key", "revoke-replay-1"))
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(header().string("X-Role-Assignment-Id", equalTo(assignmentId)));
    }

    private String createProfile(String email) throws Exception {
        UserProfileRequest request = new UserProfileRequest("Test", "User", email.toLowerCase(Locale.ROOT), "en-US", true);

        MvcResult result = mockMvc.perform(post(BASE_URL)
                        .header("Idempotency-Key", "profile-" + email)
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isCreated())
                .andReturn();

        return objectMapper.readTree(result.getResponse().getContentAsByteArray()).get("userId").asText();
    }
}
