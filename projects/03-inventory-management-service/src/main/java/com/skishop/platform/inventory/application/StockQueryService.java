package com.skishop.platform.inventory.application;

import com.skishop.platform.inventory.domain.exception.StockNotFoundException;
import com.skishop.platform.inventory.domain.model.AvailabilityView;
import com.skishop.platform.inventory.domain.model.StockSummary;
import com.skishop.platform.inventory.infrastructure.persistence.entity.StockItemEntity;
import com.skishop.platform.inventory.infrastructure.persistence.repository.StockItemRepository;
import com.skishop.platform.inventory.support.CacheNames;
import jakarta.transaction.Transactional;
import java.util.List;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

@Service
@Transactional(Transactional.TxType.SUPPORTS)
public class StockQueryService {

    private final StockItemRepository stockItemRepository;

    public StockQueryService(StockItemRepository stockItemRepository) {
        this.stockItemRepository = stockItemRepository;
    }

    @Cacheable(cacheNames = CacheNames.INVENTORY_AVAILABILITY, key = "#root.args[0] != null ? #root.args[0].toLowerCase() : ''")
    public StockSummary getStockSummary(String sku) {
        List<StockItemEntity> stockItems = stockItemRepository.findBySkuIgnoreCase(sku);
        if (stockItems.isEmpty()) {
            throw new StockNotFoundException(sku);
        }
        return StockMapper.toStockSummary(sku, stockItems);
    }

    public Page<AvailabilityView> findAvailability(AvailabilityQuery query, Pageable pageable) {
    Specification<StockItemEntity> specification = (root, cq, cb) -> cb.conjunction();

        if (query.sku().isPresent()) {
            specification = specification.and((root, cq, cb) ->
                    cb.equal(cb.lower(root.get("sku")), query.sku().get().toLowerCase()));
        }
        if (query.warehouseId().isPresent()) {
            specification = specification.and((root, cq, cb) ->
                    cb.equal(cb.lower(root.get("warehouseId")), query.warehouseId().get().toLowerCase()));
        }
        if (query.channel().isPresent()) {
            specification = specification.and((root, cq, cb) ->
                    cb.equal(cb.lower(root.get("channel")), query.channel().get().toLowerCase()));
        }

        Page<StockItemEntity> page = stockItemRepository.findAll(specification, pageable);
        return page.map(StockMapper::toAvailabilityView);
    }
}
