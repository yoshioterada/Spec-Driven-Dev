package com.skishop.platform.product.infrastructure.messaging;

import com.skishop.platform.product.application.model.ProductCatalogCommand;
import com.skishop.platform.product.application.port.out.CatalogCommandGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LoggingCatalogCommandGateway implements CatalogCommandGateway {

    private static final Logger log = LoggerFactory.getLogger(LoggingCatalogCommandGateway.class);

    @Override
    public void send(ProductCatalogCommand command) {
        log.info(
                "Catalog command dispatched (fallback) type={} productId={} sku={} changeSet={}",
                command.commandType(),
                command.productId(),
                command.sku(),
                command.changeSet());
    }
}
