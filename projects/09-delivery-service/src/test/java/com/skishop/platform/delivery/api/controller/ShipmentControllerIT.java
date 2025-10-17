package com.skishop.platform.delivery.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.delivery.api.dto.CreateShipmentRequest;
import com.skishop.platform.delivery.api.dto.PackageItemDto;
import com.skishop.platform.delivery.domain.enums.FulfillmentChannel;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration test for Shipment REST APIs.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ShipmentControllerIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @WithMockUser(authorities = "SCOPE_delivery.write")
    void createShipment_shouldReturnCreated() throws Exception {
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

        mockMvc.perform(post("/api/v1/shipments")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").exists())
            .andExpect(jsonPath("$.orderId").value(request.orderId()))
            .andExpect(jsonPath("$.status").value("CREATED"))
            .andExpect(jsonPath("$.fulfillmentChannel").value("SHIP_TO_HOME"))
            .andExpect(jsonPath("$.packages").isArray())
            .andExpect(jsonPath("$.packages[0].sku").value("SKI-MODEL-2024-001"));
    }

    @Test
    @WithMockUser(authorities = "SCOPE_delivery.read")
    void listShipments_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/api/v1/shipments")
                .param("page", "0")
                .param("size", "20"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content").isArray());
    }

    @Test
    void createShipment_withoutAuth_shouldReturnUnauthorized() throws Exception {
        CreateShipmentRequest request = CreateShipmentRequest.builder()
            .orderId("01HX5ZRJQGCZW4N3YQHXM2P1KB")
            .fulfillmentChannel(FulfillmentChannel.SHIP_TO_HOME)
            .packages(List.of(
                PackageItemDto.builder()
                    .sku("SKI-MODEL-2024-001")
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
