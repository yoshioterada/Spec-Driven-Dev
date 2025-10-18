package com.skishop.platform.delivery.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.delivery.api.dto.CreateShipmentRequest;
import com.skishop.platform.delivery.api.dto.PackageItemDto;
import com.skishop.platform.delivery.api.dto.ShipmentResponse;
import com.skishop.platform.delivery.domain.enums.FulfillmentChannel;
import com.skishop.platform.delivery.domain.enums.ShipmentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration test for Shipment APIs.
 * Tests the complete flow from API to database using Testcontainers.
 */
@AutoConfigureMockMvc
class ShipmentApiIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @WithMockUser(authorities = "SCOPE_delivery.write")
    void shouldCreateShipment() throws Exception {
        CreateShipmentRequest request = CreateShipmentRequest.builder()
            .orderId("01HX5ZRJQGCZW4N3YQHXM2P1KB")
            .fulfillmentChannel(FulfillmentChannel.SHIP_TO_HOME)
            .promisedDelivery(Instant.now().plus(3, ChronoUnit.DAYS))
            .packages(List.of(
                PackageItemDto.builder()
                    .sku("SKI-MODEL-2024-001")
                    .quantity(1)
                    .handlingNotes("Fragile")
                    .build()
            ))
            .build();

        MvcResult result = mockMvc.perform(post("/api/v1/shipments")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").exists())
            .andExpect(jsonPath("$.orderId").value(request.orderId()))
            .andExpect(jsonPath("$.status").value("CREATED"))
            .andExpect(jsonPath("$.fulfillmentChannel").value("SHIP_TO_HOME"))
            .andExpect(jsonPath("$.packages").isArray())
            .andExpect(jsonPath("$.packages[0].sku").value("SKI-MODEL-2024-001"))
            .andReturn();

        String responseBody = result.getResponse().getContentAsString();
        ShipmentResponse response = objectMapper.readValue(responseBody, ShipmentResponse.class);
        
        assertThat(response.id()).isNotNull();
        assertThat(response.status()).isEqualTo(ShipmentStatus.CREATED);
    }

    @Test
    @WithMockUser(authorities = {"SCOPE_delivery.write", "SCOPE_delivery.read"})
    void shouldCreateAndRetrieveShipment() throws Exception {
        // Create shipment
        CreateShipmentRequest request = CreateShipmentRequest.builder()
            .orderId("01HX5ZRJQGCZW4N3YQHXM2P1KC")
            .fulfillmentChannel(FulfillmentChannel.STORE_PICKUP)
            .packages(List.of(
                PackageItemDto.builder()
                    .sku("BOOT-2024-XL")
                    .quantity(2)
                    .build()
            ))
            .build();

        MvcResult createResult = mockMvc.perform(post("/api/v1/shipments")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andReturn();

        String createResponse = createResult.getResponse().getContentAsString();
        ShipmentResponse created = objectMapper.readValue(createResponse, ShipmentResponse.class);

        // Retrieve shipment
        mockMvc.perform(get("/api/v1/shipments/" + created.id()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(created.id()))
            .andExpect(jsonPath("$.orderId").value(request.orderId()))
            .andExpect(jsonPath("$.status").value("CREATED"));
    }

    @Test
    @WithMockUser(authorities = "SCOPE_delivery.write")
    void shouldSupportIdempotency() throws Exception {
        String idempotencyKey = "test-idempotency-key-123";
        
        CreateShipmentRequest request = CreateShipmentRequest.builder()
            .orderId("01HX5ZRJQGCZW4N3YQHXM2P1KD")
            .fulfillmentChannel(FulfillmentChannel.LOCKER_PICKUP)
            .packages(List.of(
                PackageItemDto.builder()
                    .sku("POLE-2024-M")
                    .quantity(2)
                    .build()
            ))
            .build();

        // First request
        MvcResult firstResult = mockMvc.perform(post("/api/v1/shipments")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andReturn();

        String firstResponse = firstResult.getResponse().getContentAsString();
        ShipmentResponse first = objectMapper.readValue(firstResponse, ShipmentResponse.class);

        // Second request with same idempotency key - should return cached response
        MvcResult secondResult = mockMvc.perform(post("/api/v1/shipments")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andReturn();

        String secondResponse = secondResult.getResponse().getContentAsString();
        ShipmentResponse second = objectMapper.readValue(secondResponse, ShipmentResponse.class);

        // Both should have the same shipment ID
        assertThat(second.id()).isEqualTo(first.id());
    }

    @Test
    @WithMockUser(authorities = "SCOPE_delivery.write")
    void shouldGenerateCarrierLabel() throws Exception {
        // Create shipment first
        CreateShipmentRequest request = CreateShipmentRequest.builder()
            .orderId("01HX5ZRJQGCZW4N3YQHXM2P1KE")
            .fulfillmentChannel(FulfillmentChannel.SHIP_TO_HOME)
            .packages(List.of(
                PackageItemDto.builder()
                    .sku("GLOVES-2024-L")
                    .quantity(1)
                    .build()
            ))
            .build();

        MvcResult createResult = mockMvc.perform(post("/api/v1/shipments")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andReturn();

        String createResponse = createResult.getResponse().getContentAsString();
        ShipmentResponse created = objectMapper.readValue(createResponse, ShipmentResponse.class);

        // Generate label
        mockMvc.perform(post("/api/v1/shipments/" + created.id() + "/labels"))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.status").value("LABEL_GENERATED"))
            .andExpect(jsonPath("$.booking").exists())
            .andExpect(jsonPath("$.booking.trackingNumber").exists())
            .andExpect(jsonPath("$.booking.carrierCode").exists());
    }

    @Test
    @WithMockUser(authorities = "SCOPE_delivery.read")
    void shouldListShipments() throws Exception {
        mockMvc.perform(get("/api/v1/shipments")
                .param("page", "0")
                .param("size", "20"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content").isArray());
    }

    @Test
    void shouldRejectUnauthorizedRequests() throws Exception {
        CreateShipmentRequest request = CreateShipmentRequest.builder()
            .orderId("01HX5ZRJQGCZW4N3YQHXM2P1KF")
            .fulfillmentChannel(FulfillmentChannel.SHIP_TO_HOME)
            .packages(List.of(
                PackageItemDto.builder()
                    .sku("TEST-SKU")
                    .quantity(1)
                    .build()
            ))
            .build();

        mockMvc.perform(post("/api/v1/shipments")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isUnauthorized());
    }
}
