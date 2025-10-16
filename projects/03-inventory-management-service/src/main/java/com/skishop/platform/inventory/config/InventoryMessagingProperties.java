package com.skishop.platform.inventory.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "inventory.messaging")
public class InventoryMessagingProperties {

    private boolean enabled = false;
    private String topicReservation = "inventory.reservation.v1";
    private String topicStock = "inventory.stock.v1";
    private String topicProduct = "inventory.product.v1";
    private String producerNamespace;
    private Sender sender = new Sender();
    private Consumer consumer = new Consumer();
    private Command command = new Command();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getTopicReservation() {
        return topicReservation;
    }

    public void setTopicReservation(String topicReservation) {
        this.topicReservation = topicReservation;
    }

    public String getTopicStock() {
        return topicStock;
    }

    public void setTopicStock(String topicStock) {
        this.topicStock = topicStock;
    }

    public String getTopicProduct() {
        return topicProduct;
    }

    public void setTopicProduct(String topicProduct) {
        this.topicProduct = topicProduct;
    }

    public String getProducerNamespace() {
        return producerNamespace;
    }

    public void setProducerNamespace(String producerNamespace) {
        this.producerNamespace = producerNamespace;
    }

    public Sender getSender() {
        return sender;
    }

    public void setSender(Sender sender) {
        this.sender = sender;
    }

    public Consumer getConsumer() {
        return consumer;
    }

    public void setConsumer(Consumer consumer) {
        this.consumer = consumer;
    }

    public Command getCommand() {
        return command;
    }

    public void setCommand(Command command) {
        this.command = command;
    }

    public static class Sender {
        private String reservation;
        private String stock;
        private String product;

        public String getReservation() {
            return reservation;
        }

        public void setReservation(String reservation) {
            this.reservation = reservation;
        }

        public String getStock() {
            return stock;
        }

        public void setStock(String stock) {
            this.stock = stock;
        }

        public String getProduct() {
            return product;
        }

        public void setProduct(String product) {
            this.product = product;
        }
    }

    public static class Consumer {
        private String catalogTopic = "catalog.product.v1";
        private String catalogSubscription = "inventory-service";
        private String salesTopic = "sales.order.v1";
        private String salesSubscription = "inventory-service";
        private String deliveryTopic = "delivery.shipment.v1";
        private String deliverySubscription = "inventory-service";
        private String returnsTopic = "support.rma.v1";
        private String returnsSubscription = "inventory-service";

        public String getCatalogTopic() {
            return catalogTopic;
        }

        public void setCatalogTopic(String catalogTopic) {
            this.catalogTopic = catalogTopic;
        }

        public String getCatalogSubscription() {
            return catalogSubscription;
        }

        public void setCatalogSubscription(String catalogSubscription) {
            this.catalogSubscription = catalogSubscription;
        }

        public String getSalesTopic() {
            return salesTopic;
        }

        public void setSalesTopic(String salesTopic) {
            this.salesTopic = salesTopic;
        }

        public String getSalesSubscription() {
            return salesSubscription;
        }

        public void setSalesSubscription(String salesSubscription) {
            this.salesSubscription = salesSubscription;
        }

        public String getDeliveryTopic() {
            return deliveryTopic;
        }

        public void setDeliveryTopic(String deliveryTopic) {
            this.deliveryTopic = deliveryTopic;
        }

        public String getDeliverySubscription() {
            return deliverySubscription;
        }

        public void setDeliverySubscription(String deliverySubscription) {
            this.deliverySubscription = deliverySubscription;
        }

        public String getReturnsTopic() {
            return returnsTopic;
        }

        public void setReturnsTopic(String returnsTopic) {
            this.returnsTopic = returnsTopic;
        }

        public String getReturnsSubscription() {
            return returnsSubscription;
        }

        public void setReturnsSubscription(String returnsSubscription) {
            this.returnsSubscription = returnsSubscription;
        }
    }

    public static class Command {
        private String catalogQueue = "catalog.product.command.v1";
        private String sender;

        public String getCatalogQueue() {
            return catalogQueue;
        }

        public void setCatalogQueue(String catalogQueue) {
            this.catalogQueue = catalogQueue;
        }

        public String getSender() {
            return sender;
        }

        public void setSender(String sender) {
            this.sender = sender;
        }
    }
}
