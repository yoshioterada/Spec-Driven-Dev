package com.skishop.platform.cart.payment;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.cart.domain.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Payment domain service for handling multi-tender payment allocations.
 * Supports loyalty points, gift cards, and credit card split payments.
 */
@Service
public class PaymentDomainService {

    private static final Logger logger = LoggerFactory.getLogger(PaymentDomainService.class);

    /**
     * Allocate split payment across multiple payment methods.
     * 
     * @param cart The cart to create allocations for
     * @param paymentRequests List of payment method requests
     * @return List of payment allocations
     */
    public List<PaymentAllocation> allocateSplit(Cart cart, List<PaymentAllocationRequest> paymentRequests) {
        logger.info("Allocating split payment for cart {}", cart.getId());

        List<PaymentAllocation> allocations = new ArrayList<>();
        BigDecimal totalAllocated = BigDecimal.ZERO;
        BigDecimal cartTotal = cart.getPayableTotal();

        // Validate total allocation matches cart total
        BigDecimal requestedTotal = paymentRequests.stream()
                .map(PaymentAllocationRequest::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (requestedTotal.compareTo(cartTotal) != 0) {
            throw new IllegalArgumentException(
                    String.format("Payment allocation total %s does not match cart total %s",
                            requestedTotal, cartTotal));
        }

        // Process each payment method in order (loyalty points first, then gift cards, then credit card)
        for (PaymentAllocationRequest request : paymentRequests) {
            PaymentAllocation allocation = new PaymentAllocation(
                    UlidCreator.getUlid().toString(),
                    cart.getId(),
                    request.paymentMethod(),
                    request.amount()
            );

            // Set payment-method-specific fields
            switch (request.paymentMethod()) {
                case LOYALTY_POINTS:
                    allocation.setLoyaltyTransactionId(request.referenceId());
                    break;
                case GIFT_CARD:
                    allocation.setGiftCardNumber(maskGiftCardNumber(request.referenceId()));
                    break;
                case CREDIT_CARD:
                    allocation.setPaymentToken(request.referenceId());
                    break;
                default:
                    allocation.setPaymentToken(request.referenceId());
            }

            allocations.add(allocation);
            totalAllocated = totalAllocated.add(request.amount());
        }

        logger.info("Created {} payment allocations totaling {}", allocations.size(), totalAllocated);
        return allocations;
    }

    /**
     * Authorize all payment allocations.
     * 
     * @param allocations List of allocations to authorize
     * @return true if all authorizations succeed, false otherwise
     */
    public boolean authorizeAllocations(List<PaymentAllocation> allocations) {
        logger.info("Authorizing {} payment allocations", allocations.size());

        for (PaymentAllocation allocation : allocations) {
            boolean authorized = authorizeAllocation(allocation);
            if (!authorized) {
                logger.error("Failed to authorize allocation {} for method {}",
                        allocation.getId(), allocation.getPaymentMethod());
                return false;
            }
        }

        logger.info("Successfully authorized all {} allocations", allocations.size());
        return true;
    }

    /**
     * Authorize a single payment allocation.
     * Placeholder implementation - will integrate with payment gateways in future.
     */
    private boolean authorizeAllocation(PaymentAllocation allocation) {
        // Placeholder authorization logic
        switch (allocation.getPaymentMethod()) {
            case LOYALTY_POINTS:
                return authorizeLoyaltyPoints(allocation);
            case GIFT_CARD:
                return authorizeGiftCard(allocation);
            case CREDIT_CARD:
            case PAY_LATER:
            case BANK_TRANSFER:
            default:
                return authorizeCreditCard(allocation);
        }
    }

    private boolean authorizeLoyaltyPoints(PaymentAllocation allocation) {
        // Placeholder: In real implementation, call loyalty service
        logger.debug("Authorizing loyalty points: transaction={}, amount={}",
                allocation.getLoyaltyTransactionId(), allocation.getAmount());

        String authCode = "LP-" + UlidCreator.getUlid().toString().substring(0, 10);
        allocation.authorize(authCode);
        return true;
    }

    private boolean authorizeGiftCard(PaymentAllocation allocation) {
        // Placeholder: In real implementation, call gift card service
        logger.debug("Authorizing gift card: card={}, amount={}",
                allocation.getGiftCardNumber(), allocation.getAmount());

        String authCode = "GC-" + UlidCreator.getUlid().toString().substring(0, 10);
        allocation.authorize(authCode);
        return true;
    }

    private boolean authorizeCreditCard(PaymentAllocation allocation) {
        // Placeholder: In real implementation, call payment gateway
        logger.debug("Authorizing credit card: token={}, amount={}",
                allocation.getPaymentToken(), allocation.getAmount());

        String authCode = "CC-" + UlidCreator.getUlid().toString().substring(0, 10);
        allocation.authorize(authCode);
        return true;
    }

    /**
     * Mask gift card number for security.
     */
    private String maskGiftCardNumber(String cardNumber) {
        if (cardNumber == null || cardNumber.length() < 4) {
            return "****";
        }
        return "****" + cardNumber.substring(cardNumber.length() - 4);
    }

    /**
     * Payment allocation request record.
     */
    public record PaymentAllocationRequest(
            PaymentMethod paymentMethod,
            BigDecimal amount,
            String referenceId  // loyalty transaction ID, gift card number, or payment token
    ) {
    }
}
