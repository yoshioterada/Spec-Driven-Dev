import { Injectable, Logger, Inject } from '@nestjs/common';
import { EdgeCacheRepository } from '../../cache/edge-cache.repository';
import {
  IAIAdviseClient,
  ISalesClient,
  ILoyaltyClient,
  ICouponClient,
  ISupportClient,
} from '../../clients/downstream-client.interface';
import {
  AI_ADVISE_CLIENT_TOKEN,
  SALES_CLIENT_TOKEN,
  LOYALTY_CLIENT_TOKEN,
  COUPON_CLIENT_TOKEN,
  SUPPORT_CLIENT_TOKEN,
} from '../../clients/downstream-client.tokens';

/**
 * Customer Experience Application Service
 * Orchestrates aggregation flows for customer-facing endpoints
 * As specified in Section 7.2.1 of the design document
 */
@Injectable()
export class CustomerExperienceAppService {
  private readonly logger = new Logger(CustomerExperienceAppService.name);

  constructor(
    private readonly cacheRepository: EdgeCacheRepository,
    @Inject(AI_ADVISE_CLIENT_TOKEN) private readonly aiClient: IAIAdviseClient,
    @Inject(SALES_CLIENT_TOKEN) private readonly salesClient: ISalesClient,
    @Inject(LOYALTY_CLIENT_TOKEN) private readonly loyaltyClient: ILoyaltyClient,
    @Inject(COUPON_CLIENT_TOKEN) private readonly couponClient: ICouponClient,
    @Inject(SUPPORT_CLIENT_TOKEN) private readonly supportClient: ISupportClient,
  ) {}

  /**
   * Compose home response with caching
   */
  async composeHomeResponse(userId: string, persona: string, idempotencyKey?: string) {
    const cacheKey = this.cacheRepository.buildCacheKey('home', persona);

    // Try cache first
    const cached = await this.cacheRepository.getSnapshot(cacheKey);
    if (cached) {
      const cacheAge = Math.floor((Date.now() - new Date(cached.cachedAt).getTime()) / 1000);
      return {
        data: {
          userId,
          ...cached.payload,
        },
        meta: {
          cached: true,
          cacheAge,
          etag: cached.etag,
        },
      };
    }

    // Aggregate data from downstream services
    this.logger.log(`Composing home response for user ${userId} from downstream services`);
    
    const [recommendations, orders, loyalty, coupons] = await Promise.all([
      this.aiClient.getRecommendations(userId, { persona }).catch((err) => {
        this.logger.warn(`Failed to fetch recommendations: ${err.message}`);
        return { recommendations: [] };
      }),
      this.salesClient.getOrderHistory(userId, undefined, 3).catch((err) => {
        this.logger.warn(`Failed to fetch orders: ${err.message}`);
        return { orders: [], pagination: { cursor: null, hasMore: false, total: 0 } };
      }),
      this.loyaltyClient.getPointsBalance(userId).catch((err) => {
        this.logger.warn(`Failed to fetch loyalty points: ${err.message}`);
        return { points: 0, tier: 'BRONZE', expiringPoints: 0, expiresAt: null };
      }),
      this.couponClient.getEligibleCoupons(userId).catch((err) => {
        this.logger.warn(`Failed to fetch coupons: ${err.message}`);
        return { coupons: [] };
      }),
    ]);

    const aggregatedData = {
      userId,
      recommendations: recommendations.recommendations,
      recentOrders: orders.orders,
      loyaltyPoints: loyalty.points,
      loyaltyTier: loyalty.tier,
      activeCoupons: coupons.coupons,
    };

    // Store in cache
    await this.cacheRepository.storeSnapshot(cacheKey, aggregatedData, persona, 60);

    return {
      data: aggregatedData,
      meta: {
        cached: false,
      },
    };
  }

  /**
   * Compose order history with pagination
   */
  async composeOrderHistory(
    userId: string,
    cursor?: string,
    limit: number = 10,
  ): Promise<any> {
    this.logger.log(`Fetching order history for user ${userId} from Sales service`);
    return await this.salesClient.getOrderHistory(userId, cursor, limit);
  }

  /**
   * Get session context
   */
  async getSessionContext(userId: string, roles: string[], scopes: string[]): Promise<any> {
    return {
      session: {
        userId,
        roles,
        scopes,
        expiresAt: new Date(Date.now() + 30 * 60 * 1000), // 30 minutes
      },
      featureFlags: {
        FEAT_FRONTEND_EDGE_REVALIDATE: false,
        SAFE_FRONTEND_SESSION_STRICT: false,
      },
    };
  }

  /**
   * Get badge counts from Support service
   */
  async getBadgeCounts(userId: string): Promise<any> {
    this.logger.log(`Fetching badge counts for user ${userId} from Support service`);
    return await this.supportClient.getBadgeCounts(userId);
  }

  /**
   * Get eligible coupons from Coupon service
   */
  async getEligibleCoupons(userId: string, segment?: string): Promise<any> {
    this.logger.log(`Fetching eligible coupons for user ${userId} from Coupon service`);
    return await this.couponClient.getEligibleCoupons(userId);
  }
}
