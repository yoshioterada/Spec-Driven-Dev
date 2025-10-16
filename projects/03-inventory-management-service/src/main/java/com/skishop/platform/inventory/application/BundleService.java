package com.skishop.platform.inventory.application;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.inventory.config.InventoryFeatureFlagsProperties;
import com.skishop.platform.inventory.domain.event.InventoryBundleComponentShortageEvent;
import com.skishop.platform.inventory.domain.event.InventoryBundleComponentShortageEvent.ComponentShortage;
import com.skishop.platform.inventory.domain.exception.BundleInactiveException;
import com.skishop.platform.inventory.domain.exception.BundleNotFoundException;
import com.skishop.platform.inventory.domain.exception.BundleValidationException;
import com.skishop.platform.inventory.domain.model.BundleAvailability;
import com.skishop.platform.inventory.infrastructure.persistence.entity.BundleComponentEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.BundleEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.StockItemEntity;
import com.skishop.platform.inventory.infrastructure.persistence.repository.BundleComponentRepository;
import com.skishop.platform.inventory.infrastructure.persistence.repository.BundleRepository;
import com.skishop.platform.inventory.infrastructure.persistence.repository.StockItemRepository;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
@Transactional
public class BundleService {

    private final BundleRepository bundleRepository;
    private final BundleComponentRepository bundleComponentRepository;
    private final StockItemRepository stockItemRepository;
    private final OutboxService outboxService;
    private final InventoryFeatureFlagsProperties featureFlags;

    public BundleService(
            BundleRepository bundleRepository,
            BundleComponentRepository bundleComponentRepository,
            StockItemRepository stockItemRepository,
            OutboxService outboxService,
            InventoryFeatureFlagsProperties featureFlags) {
        this.bundleRepository = bundleRepository;
        this.bundleComponentRepository = bundleComponentRepository;
        this.stockItemRepository = stockItemRepository;
        this.outboxService = outboxService;
        this.featureFlags = featureFlags;
    }

    public BundleAvailability getAvailability(String bundleSku) {
        BundleEntity bundleEntity = bundleRepository
                .findByBundleSkuIgnoreCase(bundleSku)
                .orElseThrow(() -> new BundleNotFoundException(bundleSku));
        if (!bundleEntity.isActive() && featureFlags.bundleAvailabilityInactiveBlockEnabled()) {
            throw new BundleInactiveException(bundleEntity.getBundleSku());
        }
        List<BundleComponentEntity> components = bundleComponentRepository.findByBundle(bundleEntity);
        if (components.isEmpty()) {
            throw new BundleValidationException("Bundle has no component definitions");
        }

        List<BundleAvailability.ComponentAvailability> componentAvailabilityList = new ArrayList<>();
        int availableBundles = Integer.MAX_VALUE;

        for (BundleComponentEntity component : components) {
            List<StockItemEntity> stockItems = stockItemRepository.findBySkuIgnoreCase(component.getComponentSku());
            int availableQuantity = stockItems.stream().mapToInt(StockItemEntity::getAvailableQuantity).sum();
            if (availableQuantity == 0) {
                availableBundles = 0;
            } else {
                availableBundles = Math.min(availableBundles, availableQuantity / component.getQuantity());
            }
            componentAvailabilityList.add(new BundleAvailability.ComponentAvailability(
                    component.getComponentSku(), component.getQuantity(), availableQuantity));
        }

        if (availableBundles == Integer.MAX_VALUE) {
            availableBundles = 0;
        }

        if (availableBundles == 0) {
            publishShortageEvent(bundleEntity.getBundleSku(), componentAvailabilityList);
        }

        return new BundleAvailability(
                bundleEntity.getBundleSku(),
                bundleEntity.getDisplayName(),
                bundleEntity.isActive(),
                availableBundles,
                componentAvailabilityList);
    }

    public boolean upsertBundle(BundleUpsertCommand command) {
        if (command.components().isEmpty()) {
            throw new BundleValidationException("Bundle must contain at least one component");
        }
        command.components().forEach(component -> {
            if (component.quantity() <= 0) {
                throw new BundleValidationException("Component quantity must be positive");
            }
        });

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
    Optional<BundleEntity> maybeExisting = bundleRepository.findByBundleSkuIgnoreCase(command.bundleSku());
    boolean created = maybeExisting.isEmpty();
        BundleEntity bundleEntity;
        if (maybeExisting.isPresent()) {
            bundleEntity = maybeExisting.get();
            bundleEntity.update(command.displayName(), command.active(), now);
        } else {
            bundleEntity = new BundleEntity(
                    UlidCreator.getUlid().toString(),
                    command.bundleSku(),
                    command.displayName(),
            command.active(),
                    now,
                    now);
            bundleRepository.save(bundleEntity);
        }

    bundleComponentRepository.deleteByBundle(bundleEntity);
    bundleComponentRepository.flush();
        List<BundleComponentEntity> components = command.components().stream()
                .map(component -> new BundleComponentEntity(
                        UlidCreator.getUlid().toString(),
                        bundleEntity,
                        component.componentSku(),
                        component.quantity(),
                        now,
                        now))
                .toList();
        bundleComponentRepository.saveAll(components);
    return created;
    }

    public void deactivateBundle(String bundleSku) {
        BundleEntity bundleEntity = bundleRepository
                .findByBundleSkuIgnoreCase(bundleSku)
                .orElseThrow(() -> new BundleNotFoundException(bundleSku));
        bundleEntity.update(bundleEntity.getDisplayName(), false, OffsetDateTime.now(ZoneOffset.UTC));
    }

    private void publishShortageEvent(String bundleSku, List<BundleAvailability.ComponentAvailability> components) {
        List<ComponentShortage> shortages = components.stream()
                .filter(component -> component.availableQuantity() < component.requiredQuantity())
                .map(component -> new ComponentShortage(
                        component.componentSku(), component.requiredQuantity(), component.availableQuantity()))
                .toList();
        if (shortages.isEmpty()) {
            return;
        }
        outboxService.enqueue(
                "Bundle",
                bundleSku,
                "Inventory.Bundle.ComponentShortage",
                new InventoryBundleComponentShortageEvent(
                        bundleSku,
                        1,
                        shortages,
                        OffsetDateTime.now(ZoneOffset.UTC)),
                null,
                null);
    }

    public record BundleUpsertCommand(
            String bundleSku,
            String displayName,
            boolean active,
            List<Component> components) {
        public record Component(String componentSku, int quantity) {}
    }
}
