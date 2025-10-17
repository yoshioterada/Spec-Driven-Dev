package com.skishop.platform.cart.dto;

import com.skishop.platform.cart.domain.Cart;
import com.skishop.platform.cart.domain.CartStatus;
import com.skishop.platform.cart.domain.Channel;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Detailed cart DTO with line items, coupons, and payments.
 */
public record CartDetailDto(
        String id,
        String userId,
        Channel channel,
        CartStatus status,
        BigDecimal merchandiseTotal,
        BigDecimal discountTotal,
        BigDecimal taxTotal,
        BigDecimal payableTotal,
        Integer version,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        List<CartLineDto> lines,
        List<CartCouponDto> coupons,
        List<CartPaymentDto> payments
) {
    
    /**
     * Factory method to create CartDetailDto from Cart entity.
     */
    public static CartDetailDto fromCart(Cart cart) {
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

