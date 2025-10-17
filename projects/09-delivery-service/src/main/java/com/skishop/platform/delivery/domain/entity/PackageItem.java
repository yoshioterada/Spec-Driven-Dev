package com.skishop.platform.delivery.domain.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * Package item entity representing an item within a shipment.
 */
@Entity
@Table(name = "package_item")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PackageItem {

    @Id
    @Column(name = "id", length = 26, nullable = false)
    private String id; // ULID

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "shipment_id", nullable = false)
    @JsonIgnore
    private Shipment shipment;

    @Column(name = "sku", nullable = false, length = 50)
    private String sku;

    @Column(name = "quantity", nullable = false)
    private int quantity;

    @Column(name = "handling_notes", length = 500)
    private String handlingNotes;
}
