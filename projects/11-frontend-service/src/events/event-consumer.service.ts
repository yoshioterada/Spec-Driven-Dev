import { Injectable, Logger, OnModuleInit } from '@nestjs/common';
import { SseGateway } from '../sse/sse.gateway';
import { EdgeCacheRepository } from '../cache/edge-cache.repository';

/**
 * Event Consumer Service
 * Handles inbound events from Azure Service Bus
 * As specified in Section 8 of the design document
 */
@Injectable()
export class EventConsumerService implements OnModuleInit {
  private readonly logger = new Logger(EventConsumerService.name);

  constructor(
    private readonly sseGateway: SseGateway,
    private readonly cacheRepository: EdgeCacheRepository,
  ) {}

  onModuleInit() {
    this.logger.log('Event consumer service initialized');
    // Phase 3: Will set up Service Bus subscriptions here
  }

  /**
   * Handle Identity.User.SessionRevoked event
   */
  async handleSessionRevoked(event: any): Promise<void> {
    this.logger.log(`Processing SessionRevoked event for user: ${event.userId}`);

    // Invalidate all cache entries for this user
    await this.cacheRepository.evictBySubject(event.userId);
    this.logger.log(`Cache evicted for user: ${event.userId}`);

    // Notify via SSE if connected
    this.sseGateway.sendToUser(event.userId, 'session-revoked', {
      message: 'Your session has been revoked',
      reason: event.reason,
    });
  }

  /**
   * Handle User.Profile.Updated event
   */
  async handleProfileUpdated(event: any): Promise<void> {
    this.logger.log(`Processing ProfileUpdated event for user: ${event.userId}`);

    // Invalidate user profile cache entries
    await this.cacheRepository.evictBySubject(event.userId);
    this.logger.log(`Profile cache evicted for user: ${event.userId}`);

    // Notify via SSE
    this.sseGateway.sendToUser(event.userId, 'profile-updated', {
      message: 'Your profile has been updated',
    });
  }

  /**
   * Handle Campaign.Coupon.Issued event
   */
  async handleCouponIssued(event: any): Promise<void> {
    this.logger.log(`Processing CouponIssued event for user: ${event.userId}`);

    // Update badge count
    this.sseGateway.broadcastBadgeUpdate(event.userId, {
      activeCoupons: event.totalCoupons || 1,
    });

    // Send notification
    this.sseGateway.broadcastNotification(event.userId, {
      type: 'coupon-issued',
      title: 'New Coupon Available',
      message: `You've received a new coupon: ${event.couponCode}`,
    });
  }

  /**
   * Handle Support.Case.Assigned event
   */
  async handleCaseAssigned(event: any): Promise<void> {
    this.logger.log(`Processing CaseAssigned event for case: ${event.caseId}`);

    // Notify assigned support staff
    if (event.assignedTo) {
      this.sseGateway.sendToUser(event.assignedTo, 'case-assigned', {
        caseId: event.caseId,
        priority: event.priority,
      });
    }
  }

  /**
   * Handle Inventory.Stock.ReservationExpiring event
   */
  async handleReservationExpiring(event: any): Promise<void> {
    this.logger.log(`Processing ReservationExpiring event: ${event.reservationId}`);

    // Notify user about expiring reservation
    if (event.userId) {
      this.sseGateway.sendToUser(event.userId, 'reservation-expiring', {
        reservationId: event.reservationId,
        expiresIn: event.expiresIn,
        message: 'Your cart reservation is about to expire',
      });
    }
  }

  /**
   * Handle Order.Order.Created event
   */
  async handleOrderCreated(event: any): Promise<void> {
    this.logger.log(`Processing OrderCreated event: ${event.orderId}`);

    // Invalidate user's order history cache
    if (event.userId) {
      const cacheKey = `edge:customer:orders:${event.userId}`;
      await this.cacheRepository.evictBySubject(event.userId);
      this.logger.log(`Order cache evicted for user: ${event.userId}`);

      // Notify user about order creation
      this.sseGateway.sendToUser(event.userId, 'order-created', {
        orderId: event.orderId,
        total: event.total,
        message: 'Your order has been created successfully',
      });
    }
  }

  /**
   * Handle Order.Order.StatusChanged event
   */
  async handleOrderStatusChanged(event: any): Promise<void> {
    this.logger.log(`Processing OrderStatusChanged event: ${event.orderId} -> ${event.newStatus}`);

    // Invalidate user's order history cache
    if (event.userId) {
      await this.cacheRepository.evictBySubject(event.userId);

      // Send real-time update via SSE
      this.sseGateway.sendToUser(event.userId, 'order-status-updated', {
        orderId: event.orderId,
        status: event.newStatus,
        message: `Your order is now ${event.newStatus.toLowerCase()}`,
      });
    }
  }

  /**
   * Handle Inventory.Stock.Updated event
   */
  async handleStockUpdated(event: any): Promise<void> {
    this.logger.log(`Processing StockUpdated event for SKU: ${event.sku}`);

    // Invalidate product cache entries that might include this SKU
    const productCachePattern = `edge:*:product:${event.sku}`;
    // Note: In production, you'd want a more efficient cache invalidation strategy
    
    // If stock is low, send admin alerts
    if (event.currentStock <= event.lowStockThreshold) {
      this.sseGateway.broadcastToAdmins('low-stock-alert', {
        sku: event.sku,
        productName: event.productName,
        currentStock: event.currentStock,
        threshold: event.lowStockThreshold,
      });
    }
  }

  /**
   * Handle Payment.Payment.Completed event
   */
  async handlePaymentCompleted(event: any): Promise<void> {
    this.logger.log(`Processing PaymentCompleted event: ${event.paymentId}`);

    if (event.userId) {
      // Update user's order status and loyalty points cache
      await this.cacheRepository.evictBySubject(event.userId);

      // Notify user about successful payment
      this.sseGateway.sendToUser(event.userId, 'payment-completed', {
        paymentId: event.paymentId,
        orderId: event.orderId,
        amount: event.amount,
        message: 'Payment completed successfully',
      });
    }
  }

  /**
   * Handle Payment.Payment.Failed event
   */
  async handlePaymentFailed(event: any): Promise<void> {
    this.logger.log(`Processing PaymentFailed event: ${event.paymentId}`);

    if (event.userId) {
      // Notify user about failed payment
      this.sseGateway.sendToUser(event.userId, 'payment-failed', {
        paymentId: event.paymentId,
        orderId: event.orderId,
        reason: event.failureReason,
        message: 'Payment failed. Please try again.',
      });
    }
  }

  /**
   * Handle Loyalty.Points.Accrued event
   */
  async handlePointsAccrued(event: any): Promise<void> {
    this.logger.log(`Processing PointsAccrued event for user: ${event.userId}`);

    if (event.userId) {
      // Invalidate loyalty points cache
      await this.cacheRepository.evictBySubject(event.userId);

      // Update user's points badge
      this.sseGateway.sendToUser(event.userId, 'points-accrued', {
        pointsEarned: event.pointsEarned,
        newBalance: event.newBalance,
        tier: event.tier,
        message: `You earned ${event.pointsEarned} loyalty points!`,
      });
    }
  }

  /**
   * Handle Loyalty.Tier.Changed event
   */
  async handleTierChanged(event: any): Promise<void> {
    this.logger.log(`Processing TierChanged event for user: ${event.userId}`);

    if (event.userId) {
      // Invalidate user's profile and loyalty cache
      await this.cacheRepository.evictBySubject(event.userId);

      // Congratulate user on tier upgrade
      this.sseGateway.sendToUser(event.userId, 'tier-upgraded', {
        oldTier: event.oldTier,
        newTier: event.newTier,
        benefits: event.newBenefits,
        message: `Congratulations! You've been upgraded to ${event.newTier} tier!`,
      });
    }
  }

  /**
   * Handle Campaign.Promotion.Started event
   */
  async handlePromotionStarted(event: any): Promise<void> {
    this.logger.log(`Processing PromotionStarted event: ${event.promotionId}`);

    // Broadcast to all eligible users
    if (event.targetSegment === 'ALL') {
      this.sseGateway.broadcastToAllUsers('promotion-started', {
        promotionId: event.promotionId,
        title: event.title,
        description: event.description,
        discountPercent: event.discountPercent,
        validUntil: event.validUntil,
      });
    }
  }

  /**
   * Process generic event (used for testing and fallback)
   */
  async processEvent(eventType: string, eventData: any): Promise<void> {
    try {
      switch (eventType) {
        case 'Identity.User.SessionRevoked':
          await this.handleSessionRevoked(eventData);
          break;
        case 'User.Profile.Updated':
          await this.handleProfileUpdated(eventData);
          break;
        case 'Campaign.Coupon.Issued':
          await this.handleCouponIssued(eventData);
          break;
        case 'Support.Case.Assigned':
          await this.handleCaseAssigned(eventData);
          break;
        case 'Inventory.Stock.ReservationExpiring':
          await this.handleReservationExpiring(eventData);
          break;
        case 'Order.Order.Created':
          await this.handleOrderCreated(eventData);
          break;
        case 'Order.Order.StatusChanged':
          await this.handleOrderStatusChanged(eventData);
          break;
        case 'Inventory.Stock.Updated':
          await this.handleStockUpdated(eventData);
          break;
        case 'Payment.Payment.Completed':
          await this.handlePaymentCompleted(eventData);
          break;
        case 'Payment.Payment.Failed':
          await this.handlePaymentFailed(eventData);
          break;
        case 'Loyalty.Points.Accrued':
          await this.handlePointsAccrued(eventData);
          break;
        case 'Loyalty.Tier.Changed':
          await this.handleTierChanged(eventData);
          break;
        case 'Campaign.Promotion.Started':
          await this.handlePromotionStarted(eventData);
          break;
        default:
          this.logger.warn(`Unknown event type: ${eventType}`);
      }
    } catch (error) {
      this.logger.error(`Error processing event ${eventType}: ${error.message}`, error.stack);
    }
  }
}
