package com.skishop.platform.product.infrastructure.backfill;

import com.skishop.platform.inventory.config.InventoryCatalogClientProperties;
import com.skishop.platform.product.application.model.CatalogProductPage;
import com.skishop.platform.product.application.model.CatalogProductPayload;
import com.skishop.platform.product.infrastructure.sync.CatalogProductRestClient;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.item.ItemStreamException;
import org.springframework.batch.item.ItemStreamReader;
import org.springframework.lang.Nullable;

public class CatalogProductPageItemReader implements ItemStreamReader<CatalogProductPayload> {

    private static final Logger log = LoggerFactory.getLogger(CatalogProductPageItemReader.class);
    private static final String STATE_CURSOR = "catalogProductCursor";

    private final CatalogProductRestClient restClient;
    private final InventoryCatalogClientProperties properties;
    private final Counter pageCounter;
    private final AtomicLong totalRead = new AtomicLong(0);

    private Iterator<CatalogProductPayload> currentIterator = List.<CatalogProductPayload>of().iterator();
    private String nextCursor;
    private boolean finished;

    public CatalogProductPageItemReader(
            CatalogProductRestClient restClient,
            InventoryCatalogClientProperties properties,
            MeterRegistry meterRegistry) {
        this.restClient = Objects.requireNonNull(restClient);
        this.properties = Objects.requireNonNull(properties);
        this.pageCounter = meterRegistry.counter("inventory.product.backfill.pages.processed");
    }

    @Override
    @Nullable
    public CatalogProductPayload read() {
        if (finished) {
            log.debug("Backfill reader exhausted after processing {} products", totalRead.get());
            return null;
        }

        if (!currentIterator.hasNext()) {
            CatalogProductPage page = restClient.fetchProductPage(nextCursor, properties.backfillPageSize());
            List<CatalogProductPayload> products = page.products();
            if (products.isEmpty()) {
                finished = true;
                log.info("Backfill reader fetched empty page; marking job complete. cursor={}", nextCursor);
                return null;
            }

            pageCounter.increment();
            totalRead.addAndGet(products.size());
            currentIterator = products.iterator();
            nextCursor = page.nextCursorOptional().orElse(null);
            if (!currentIterator.hasNext()) {
                finished = nextCursor == null;
                return read();
            }
        }

        CatalogProductPayload payload = currentIterator.next();
        if (!currentIterator.hasNext() && nextCursor == null) {
            finished = true;
        }
        return payload;
    }

    @Override
    public void open(@org.springframework.lang.NonNull ExecutionContext executionContext) throws ItemStreamException {
        this.nextCursor = executionContext.getString(STATE_CURSOR, "");
        this.currentIterator = List.<CatalogProductPayload>of().iterator();
        this.finished = false;
    }

    @Override
    public void update(@org.springframework.lang.NonNull ExecutionContext executionContext) throws ItemStreamException {
        if (nextCursor != null) {
            executionContext.putString(STATE_CURSOR, nextCursor);
        }
    }

    @Override
    public void close() throws ItemStreamException {
        this.currentIterator = List.<CatalogProductPayload>of().iterator();
        this.nextCursor = null;
        this.finished = true;
    }
}
