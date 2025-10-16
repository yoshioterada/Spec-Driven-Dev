package com.skishop.platform.product;

import static org.assertj.core.api.Assertions.assertThat;

import com.skishop.platform.product.api.ProductController;
import com.skishop.platform.product.application.port.in.ProductCommandInboundPort;
import com.skishop.platform.product.application.port.in.ProductQueryInboundPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import com.skishop.platform.inventory.InventoryManagementServiceApplication;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(classes = InventoryManagementServiceApplication.class)
class ProductBeanRegistrationTest {

    @Autowired(required = false)
    private ProductCommandInboundPort productCommandInboundPort;

    @Autowired(required = false)
    private ProductQueryInboundPort productQueryInboundPort;

    @Autowired(required = false)
    private ProductController productController;

    @Test
    void beansShouldBePresent() {
        assertThat(productCommandInboundPort)
                .as("ProductCommandInboundPort should be registered")
                .isNotNull();
        assertThat(productQueryInboundPort)
                .as("ProductQueryInboundPort should be registered")
                .isNotNull();
        assertThat(productController)
                .as("ProductController should be registered")
                .isNotNull();
    }
}
