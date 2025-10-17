package com.skishop.platform.cart.service;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.cart.domain.*;
import com.skishop.platform.cart.dto.*;
import com.skishop.platform.cart.event.DomainEventFactory;
import com.skishop.platform.cart.repository.CartRepository;
import com.skishop.platform.cart.repository.OutboxEventRepository;
import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Application service for cart operations.
 * Handles cart creation, mutation, and lifecycle management.
 */
@Service
public class CartService {

    private static final Logger logger = LoggerFactory.getLogger(CartService.class);

    private final CartRepository cartRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final PricingService pricingService;
    private final DomainEventFactory domainEventFactory;

    public CartService(CartRepository cartRepository,
                       OutboxEventRepository outboxEventRepository,
                       PricingService pricingService,
                       DomainEventFactory domainEventFactory) {
        this.cartRepository = cartRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.pricingService = pricingService;
        this.domainEventFactory = domainEventFactory;
    }

    /**
     * Create a new cart for a user.
     */
    @Transactional
    public CartSummaryDto createCart(CreateCartRequest request) {
        String cartId = UlidCreator.getUlid().toString();
        String userId = request.userId() != null ? request.userId() : "anonymous-" + UlidCreator.getUlid().toString();

        Cart cart = new Cart(cartId, userId, request.channel());
        cart = cartRepository.save(cart);

        // Emit Cart.Cart.Created event
        OutboxEvent event = domainEventFactory.createCartCreatedEvent(cart, null);
        outboxEventRepository.save(event);

        logger.info("Created cart {} for user {} via channel {}", cartId, userId, request.channel());

        return toCartSummaryDto(cart);
    }

    /**
     * Add an item to the cart.
     */
    @Transactional
    public CartDetailDto addItem(String cartId, AddItemRequest request) {
        Cart cart = cartRepository.findByIdForUpdate(cartId)
                .orElseThrow(() -> new CartNotFoundException("Cart not found: " + cartId));

        if (cart.getStatus() != CartStatus.ACTIVE) {
            throw new IllegalStateException("Cannot modify cart in status: " + cart.getStatus());
        }

        // Check if item already exists
        CartLine existingLine = cart.getLines().stream()
                .filter(line -> line.getSku().equals(request.sku()))
                .findFirst()
                .orElse(null);

        if (existingLine != null) {
            // Update quantity
            existingLine.setQuantity(existingLine.getQuantity() + request.quantity());
        } else {
            // Create new line (price would come from pricing service in real implementation)
            String lineId = UlidCreator.getUlid().toString();
            BigDecimal unitPrice = BigDecimal.valueOf(100.00); // Placeholder
            CartLine line = new CartLine(lineId, request.sku(), request.quantity(), unitPrice);
            if (request.attributes() != null) {
                line.getAttributes().putAll(request.attributes());
            }
            cart.addLine(line);
        }

        // Recalculate totals
        recalculateTotals(cart);

        cart = cartRepository.save(cart);

        // Emit Cart.Cart.Updated event
        OutboxEvent event = domainEventFactory.createCartUpdatedEvent(cart, "Item added to cart", null);
        outboxEventRepository.save(event);

        logger.info("Added item {} to cart {}", request.sku(), cartId);

        return toCartDetailDto(cart);
    }

    /**
     * Update item quantity in the cart.
     */
    @Transactional
    public CartDetailDto updateQuantity(String cartId, String itemId, UpdateQuantityRequest request) {
        Cart cart = cartRepository.findByIdForUpdate(cartId)
                .orElseThrow(() -> new CartNotFoundException("Cart not found: " + cartId));

        CartLine line = cart.getLines().stream()
                .filter(l -> l.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Item not found: " + itemId));

        line.setQuantity(request.quantity());

        // Recalculate totals
        recalculateTotals(cart);

        cart = cartRepository.save(cart);

        // Emit Cart.Cart.Updated event
        OutboxEvent event = domainEventFactory.createCartUpdatedEvent(cart, "Item quantity updated", null);
        outboxEventRepository.save(event);

        logger.info("Updated item {} quantity to {} in cart {}", itemId, request.quantity(), cartId);

        return toCartDetailDto(cart);
    }

    /**
     * Remove an item from the cart.
     */
    @Transactional
    public void removeItem(String cartId, String itemId) {
        Cart cart = cartRepository.findByIdForUpdate(cartId)
                .orElseThrow(() -> new CartNotFoundException("Cart not found: " + cartId));

        CartLine line = cart.getLines().stream()
                .filter(l -> l.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Item not found: " + itemId));

        cart.removeLine(line);

        // Recalculate totals
        recalculateTotals(cart);

        cartRepository.save(cart);

        // Emit Cart.Cart.Updated event
        OutboxEvent event = domainEventFactory.createCartUpdatedEvent(cart, "Item removed from cart", null);
        outboxEventRepository.save(event);

        logger.info("Removed item {} from cart {}", itemId, cartId);
    }

    /**
     * Get cart details.
     */
    @Transactional
    public CartDetailDto getCart(String cartId) {
        Cart cart = cartRepository.findById(cartId)
                .orElseThrow(() -> new CartNotFoundException("Cart not found: " + cartId));

        return toCartDetailDto(cart);
    }

    /**
     * List carts for a user.
     */
    @Transactional
    public List<CartSummaryDto> listCarts(String userId) {
        List<Cart> carts = cartRepository.findByUserId(userId);
        return carts.stream()
                .map(this::toCartSummaryDto)
                .collect(Collectors.toList());
    }

    /**
     * Apply coupon to cart.
     * Spec: §6.1 - POST /api/v1/carts/{cartId}/coupons
     */
    @Transactional
    public CartDetailDto applyCoupon(String cartId, String couponCode) {
        Cart cart = cartRepository.findById(cartId)
                .orElseThrow(() -> new CartNotFoundException("Cart not found: " + cartId));

        // In production, this would validate with pricing service
        logger.info("Applying coupon {} to cart {}", couponCode, cartId);
        
        // Create coupon (simplified - production would validate first)
        CartCoupon coupon = new CartCoupon(
            UlidCreator.getUlid().toString(),
            couponCode,
            BigDecimal.TEN // Placeholder discount
        );
        cart.addCoupon(coupon);
        
        recalculateTotals(cart);
        cart = cartRepository.save(cart);

        OutboxEvent event = domainEventFactory.createCartUpdatedEvent(cart, "Coupon applied", null);
        outboxEventRepository.save(event);

        return toCartDetailDto(cart);
    }

    /**
     * Remove coupon from cart.
     * Spec: §6.1 - DELETE /api/v1/carts/{cartId}/coupons/{couponCode}
     */
    @Transactional
    public void removeCoupon(String cartId, String couponCode) {
        Cart cart = cartRepository.findById(cartId)
                .orElseThrow(() -> new CartNotFoundException("Cart not found: " + cartId));

        logger.info("Removing coupon {} from cart {}", couponCode, cartId);
        
        cart.getCoupons().removeIf(c -> c.getCouponCode().equals(couponCode));
        
        recalculateTotals(cart);
        cartRepository.save(cart);

        OutboxEvent event = domainEventFactory.createCartUpdatedEvent(cart, "Coupon removed", null);
        outboxEventRepository.save(event);
    }

    /**
     * Add payment method to cart.
     * Spec: §6.1 - POST /api/v1/carts/{cartId}/payments
     */
    @Transactional
    public CartDetailDto addPaymentMethod(String cartId, com.skishop.platform.cart.controller.CartPaymentController.AddPaymentRequest request) {
        Cart cart = cartRepository.findById(cartId)
                .orElseThrow(() -> new CartNotFoundException("Cart not found: " + cartId));

        logger.info("Adding payment method {} to cart {}", request.method(), cartId);
        
        // Create payment allocation
        CartPayment payment = new CartPayment(
            UlidCreator.getUlid().toString(),
            PaymentMethod.valueOf(request.method()),
            request.amount()
        );
        cart.addPayment(payment);
        
        cart = cartRepository.save(cart);

        OutboxEvent event = domainEventFactory.createCartUpdatedEvent(cart, "Payment method added", null);
        outboxEventRepository.save(event);

        return toCartDetailDto(cart);
    }

    /**
     * Remove payment method from cart.
     * Spec: §6.1 - DELETE /api/v1/carts/{cartId}/payments/{paymentId}
     */
    @Transactional
    public void removePaymentMethod(String cartId, String paymentId) {
        Cart cart = cartRepository.findById(cartId)
                .orElseThrow(() -> new CartNotFoundException("Cart not found: " + cartId));

        logger.info("Removing payment {} from cart {}", paymentId, cartId);
        
        cart.getPayments().removeIf(p -> p.getId().equals(paymentId));
        cartRepository.save(cart);

        OutboxEvent event = domainEventFactory.createCartUpdatedEvent(cart, "Payment method removed", null);
        outboxEventRepository.save(event);
    }

    /**
     * Recalculate cart totals.
     */
    private void recalculateTotals(Cart cart) {
        BigDecimal merchandiseTotal = cart.getLines().stream()
                .map(CartLine::getExtendedPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal discountTotal = cart.getCoupons().stream()
                .filter(c -> c.getStatus() == CouponStatus.APPLIED)
                .map(CartCoupon::getDiscountAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal subtotal = merchandiseTotal.subtract(discountTotal);
        BigDecimal taxTotal = pricingService.calculateTax(subtotal);
        BigDecimal payableTotal = subtotal.add(taxTotal);

        cart.setMerchandiseTotal(merchandiseTotal);
        cart.setDiscountTotal(discountTotal);
        cart.setTaxTotal(taxTotal);
        cart.setPayableTotal(payableTotal);
    }

    /**
     * Convert Cart to CartSummaryDto.
     */
    private CartSummaryDto toCartSummaryDto(Cart cart) {
        return new CartSummaryDto(
                cart.getId(),
                cart.getUserId(),
                cart.getChannel(),
                cart.getStatus(),
                cart.getMerchandiseTotal(),
                cart.getDiscountTotal(),
                cart.getTaxTotal(),
                cart.getPayableTotal(),
                cart.getLines().size(),
                cart.getVersion(),
                cart.getCreatedAt(),
                cart.getUpdatedAt()
        );
    }

    /**
     * Convert Cart to CartDetailDto.
     */
    private CartDetailDto toCartDetailDto(Cart cart) {
        List<CartLineDto> lines = cart.getLines().stream()
                .map(line -> new CartLineDto(
                        line.getId(),
                        line.getSku(),
                        line.getQuantity(),
                        line.getUnitPrice(),
                        line.getExtendedPrice(),
                        line.getReservationId(),
                        line.getAttributes(),
                        line.getCreatedAt()
                ))
                .collect(Collectors.toList());

        List<CartCouponDto> coupons = cart.getCoupons().stream()
                .map(coupon -> new CartCouponDto(
                        coupon.getId(),
                        coupon.getCouponCode(),
                        coupon.getDiscountAmount(),
                        coupon.getStatus(),
                        coupon.getCreatedAt()
                ))
                .collect(Collectors.toList());

        List<CartPaymentDto> payments = cart.getPayments().stream()
                .map(payment -> new CartPaymentDto(
                        payment.getId(),
                        payment.getPaymentIntentId(),
                        payment.getMethod(),
                        payment.getAmount(),
                        payment.getStatus(),
                        payment.getAuthorizedAt(),
                        payment.getCreatedAt()
                ))
                .collect(Collectors.toList());

        return new CartDetailDto(
                cart.getId(),
                cart.getUserId(),
                cart.getChannel(),
                cart.getStatus(),
                cart.getMerchandiseTotal(),
                cart.getDiscountTotal(),
                cart.getTaxTotal(),
                cart.getPayableTotal(),
                cart.getVersion(),
                cart.getCreatedAt(),
                cart.getUpdatedAt(),
                lines,
                coupons,
                payments
        );
    }
}
