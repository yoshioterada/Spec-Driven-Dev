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
   * Process generic event (used for testing and fallback)
   */
  async processEvent(eventType: string, eventData: any): Promise<void> {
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
      default:
        this.logger.warn(`Unknown event type: ${eventType}`);
    }
  }
}
