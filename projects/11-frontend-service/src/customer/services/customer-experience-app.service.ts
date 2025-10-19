import { Injectable, Logger, Inject } from '@nestjs/common';
import { EdgeCacheRepository } from '../../cache/edge-cache.repository';
import {
  IAIAdviseClient,
  ISalesClient,
  ILoyaltyClient,
  ICouponClient,
  ISupportClient,
  ICatalogClient,
  IUserClient,
} from '../../clients/downstream-client.interface';
import {
  AI_ADVISE_CLIENT_TOKEN,
  SALES_CLIENT_TOKEN,
  LOYALTY_CLIENT_TOKEN,
  COUPON_CLIENT_TOKEN,
  SUPPORT_CLIENT_TOKEN,
  CATALOG_CLIENT_TOKEN,
  USER_CLIENT_TOKEN,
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
    @Inject(CATALOG_CLIENT_TOKEN) private readonly catalogClient: ICatalogClient,
    @Inject(USER_CLIENT_TOKEN) private readonly userClient: IUserClient,
  ) {}

  /**
   * Compose home response with enhanced multi-service aggregation and caching
   */
  async composeHomeResponse(userId: string, persona: string, idempotencyKey?: string) {
    const cacheKey = this.cacheRepository.buildCacheKey('home', persona, userId);

    // Try cache first with stale-while-revalidate pattern
    const cached = await this.cacheRepository.getSnapshot(cacheKey);
    if (cached) {
      const cacheAge = Math.floor((Date.now() - new Date(cached.cachedAt).getTime()) / 1000);
      
      // Return cached data if fresh (< 30 seconds)
      if (cacheAge < 30) {
        return {
          data: {
            userId,
            ...cached.payload,
          },
          meta: {
            cached: true,
            cacheAge,
            etag: cached.etag,
            fresh: true,
          },
        };
      }
      
      // For stale cache (30-300 seconds), return cached data but trigger background refresh
      if (cacheAge < 300) {
        // Background refresh (fire and forget)
        this.refreshHomeDataInBackground(userId, persona, cacheKey).catch((err) => {
          this.logger.warn(`Background refresh failed: ${err.message}`);
        });

        return {
          data: {
            userId,
            ...cached.payload,
          },
          meta: {
            cached: true,
            cacheAge,
            etag: cached.etag,
            fresh: false,
            refreshing: true,
          },
        };
      }
    }

    // Fetch fresh data
    return this.fetchFreshHomeData(userId, persona, cacheKey);
  }

  /**
   * Fetch fresh home data from all services
   */
  private async fetchFreshHomeData(userId: string, persona: string, cacheKey: string) {
    this.logger.log(`Composing fresh home response for user ${userId} from downstream services`);
    
    // Parallel fetch with comprehensive error handling
    const [
      recommendations,
      orders,
      loyalty,
      coupons,
      userProfile,
      popularProducts,
      supportCases,
    ] = await Promise.allSettled([
      this.aiClient.getRecommendations(userId, { persona }),
      this.salesClient.getOrderHistory(userId, undefined, 3),
      this.loyaltyClient.getPointsBalance(userId),
      this.couponClient.getEligibleCoupons(userId),
      this.userClient.getProfile(userId),
      this.catalogClient.getPopularProducts(6),
      this.supportClient.getBadgeCounts(userId),
    ]);

    // Process results with fallbacks
    const aggregatedData = {
      userId,
      // AI Recommendations with fallback to popular products
      recommendations: this.extractValue(recommendations, 'recommendations', []),
      fallbackRecommendations: this.extractValue(popularProducts, 'products', []).slice(0, 3),
      
      // Recent orders
      recentOrders: this.extractValue(orders, 'orders', []),
      ordersPagination: this.extractValue(orders, 'pagination', { cursor: null, hasMore: false, total: 0 }),
      
      // Loyalty information
      loyaltyPoints: this.extractValue(loyalty, 'points', 0),
      loyaltyTier: this.extractValue(loyalty, 'tier', 'BRONZE'),
      expiringPoints: this.extractValue(loyalty, 'expiringPoints', 0),
      pointsExpiresAt: this.extractValue(loyalty, 'expiresAt', null),
      
      // Active coupons
      activeCoupons: this.extractValue(coupons, 'coupons', []),
      
      // User profile summary
      userProfile: {
        name: this.extractValue(userProfile, 'name', 'Guest'),
        email: this.extractValue(userProfile, 'email', ''),
        preferences: this.extractValue(userProfile, 'preferences', {}),
      },
      
      // Popular/trending products
      popularProducts: this.extractValue(popularProducts, 'products', []),
      
      // Support summary (badge counts)
      supportBadges: {
        unreadNotifications: this.extractValue(supportCases, 'unreadNotifications', 0),
        openCases: this.extractValue(supportCases, 'openCases', 0),
        pendingReturns: this.extractValue(supportCases, 'pendingReturns', 0),
      },
      
      // Timestamps
      lastUpdated: new Date().toISOString(),
      dataFreshness: {
        recommendations: recommendations.status === 'fulfilled',
        orders: orders.status === 'fulfilled',
        loyalty: loyalty.status === 'fulfilled',
        coupons: coupons.status === 'fulfilled',
        profile: userProfile.status === 'fulfilled',
        support: supportCases.status === 'fulfilled',
        popularProducts: popularProducts.status === 'fulfilled',
      },
    };

    // Store in cache with TTL based on data sensitivity
    await this.cacheRepository.storeSnapshot(cacheKey, aggregatedData, persona, 60);

    return {
      data: aggregatedData,
      meta: {
        cached: false,
        aggregatedServices: 7,
        fallbacksUsed: this.countFallbacks([recommendations, orders, loyalty, coupons, userProfile, popularProducts, supportCases]),
      },
    };
  }

  /**
   * Background refresh for stale-while-revalidate pattern
   */
  private async refreshHomeDataInBackground(userId: string, persona: string, cacheKey: string) {
    try {
      const freshData = await this.fetchFreshHomeData(userId, persona, cacheKey);
      this.logger.log(`Background refresh completed for user ${userId}`);
    } catch (error) {
      this.logger.error(`Background refresh failed for user ${userId}: ${error.message}`);
    }
  }

  /**
   * Extract value from Promise.allSettled result with fallback
   */
  private extractValue(result: PromiseSettledResult<any>, key: string, fallback: any): any {
    if (result.status === 'fulfilled' && result.value && result.value[key] !== undefined) {
      return result.value[key];
    }
    
    if (result.status === 'rejected') {
      this.logger.warn(`Service call failed: ${result.reason?.message}`);
    }
    
    return fallback;
  }

  /**
   * Count the number of services that required fallbacks
   */
  private countFallbacks(results: PromiseSettledResult<any>[]): number {
    return results.filter(result => result.status === 'rejected').length;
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

  /**
   * Advanced product search with personalization and caching
   */
  async searchProducts(
    userId: string,
    searchParams: {
      searchTerm?: string;
      category?: string;
      filters?: Record<string, any>;
      sort?: string;
      page?: number;
      size?: number;
    },
  ): Promise<any> {
    const cacheKey = this.cacheRepository.buildCacheKey(
      'search',
      JSON.stringify(searchParams),
      userId,
    );

    // Check cache first
    const cached = await this.cacheRepository.getSnapshot(cacheKey);
    if (cached) {
      const cacheAge = Math.floor((Date.now() - new Date(cached.cachedAt).getTime()) / 1000);
      
      // Search results are cached for shorter duration (30 seconds)
      if (cacheAge < 30) {
        return {
          ...cached.payload,
          meta: {
            cached: true,
            cacheAge,
            etag: cached.etag,
          },
        };
      }
    }

    this.logger.log(`Performing advanced product search for user ${userId}`);

    // Parallel fetch search results and personalization data
    const [searchResults, userProfile, recommendations] = await Promise.allSettled([
      this.catalogClient.searchProducts(searchParams),
      this.userClient.getProfile(userId),
      this.aiClient.getRecommendations(userId, { persona: 'shopper' }),
    ]);

    // Process search results
    const products = this.extractValue(searchResults, 'products', []);
    const pagination = this.extractValue(searchResults, 'pagination', {});
    const facets = this.extractValue(searchResults, 'facets', {});

    // Add personalization layer
    const userPreferences = this.extractValue(userProfile, 'preferences', {});
    const personalizedRecommendations = this.extractValue(recommendations, 'recommendations', []);

    // Enhance products with personalization signals
    const enhancedProducts = products.map((product: any) => ({
      ...product,
      personalizedScore: this.calculatePersonalizationScore(product, userPreferences, personalizedRecommendations),
      isRecommended: personalizedRecommendations.some((rec: any) => rec.id === product.id),
    }));

    const result = {
      products: enhancedProducts,
      pagination,
      facets,
      personalization: {
        appliedPreferences: userPreferences,
        recommendationCount: personalizedRecommendations.length,
        personalizationEnabled: userProfile.status === 'fulfilled',
      },
      searchTerm: searchParams.searchTerm,
      totalResults: pagination.total || 0,
    };

    // Cache the results
    await this.cacheRepository.storeSnapshot(cacheKey, result, 'search', 30);

    return {
      ...result,
      meta: {
        cached: false,
        searchDuration: Date.now() - Date.now(), // Placeholder for actual timing
      },
    };
  }

  /**
   * Get personalized product recommendations
   */
  async getPersonalizedRecommendations(
    userId: string,
    context: {
      page?: string;
      category?: string;
      productId?: string;
      persona?: string;
    } = {},
  ): Promise<any> {
    const cacheKey = this.cacheRepository.buildCacheKey(
      'recommendations',
      JSON.stringify(context),
      userId,
    );

    // Check cache
    const cached = await this.cacheRepository.getSnapshot(cacheKey);
    if (cached && Math.floor((Date.now() - new Date(cached.cachedAt).getTime()) / 1000) < 60) {
      return cached.payload;
    }

    this.logger.log(`Generating personalized recommendations for user ${userId}`);

    // Fetch recommendations from AI service with context
    const [recommendations, popularProducts, userProfile] = await Promise.allSettled([
      this.aiClient.getRecommendations(userId, context),
      this.catalogClient.getPopularProducts(10),
      this.userClient.getProfile(userId),
    ]);

    const aiRecommendations = this.extractValue(recommendations, 'recommendations', []);
    const fallbackProducts = this.extractValue(popularProducts, 'products', []);
    const preferences = this.extractValue(userProfile, 'preferences', {});

    // Combine AI recommendations with fallback logic
    const finalRecommendations = [
      ...aiRecommendations,
      ...fallbackProducts.slice(0, Math.max(0, 10 - aiRecommendations.length)),
    ];

    const result = {
      recommendations: finalRecommendations.slice(0, 10),
      context,
      personalizationLevel: aiRecommendations.length > 0 ? 'HIGH' : 'FALLBACK',
      generatedAt: new Date().toISOString(),
    };

    // Cache recommendations
    await this.cacheRepository.storeSnapshot(cacheKey, result, 'recommendations', 60);

    return result;
  }

  /**
   * Get comprehensive dashboard data for customer portal
   */
  async getCustomerDashboard(userId: string): Promise<any> {
    const cacheKey = this.cacheRepository.buildCacheKey('dashboard', userId);

    // Check cache with longer TTL for dashboard data
    const cached = await this.cacheRepository.getSnapshot(cacheKey);
    if (cached && Math.floor((Date.now() - new Date(cached.cachedAt).getTime()) / 1000) < 120) {
      return cached.payload;
    }

    this.logger.log(`Composing customer dashboard for user ${userId}`);

    // Fetch all dashboard components in parallel
    const [
      recentOrders,
      loyaltyStatus,
      activeCoupons,
      supportStatus,
      recommendations,
      userProfile,
    ] = await Promise.allSettled([
      this.salesClient.getOrderHistory(userId, undefined, 5),
      this.loyaltyClient.getPointsBalance(userId),
      this.couponClient.getEligibleCoupons(userId),
      this.supportClient.getBadgeCounts(userId),
      this.aiClient.getRecommendations(userId, { persona: 'dashboard' }),
      this.userClient.getProfile(userId),
    ]);

    const dashboard = {
      userId,
      summary: {
        totalOrders: this.extractValue(recentOrders, 'pagination', { total: 0 }).total,
        loyaltyPoints: this.extractValue(loyaltyStatus, 'points', 0),
        activeCouponsCount: this.extractValue(activeCoupons, 'coupons', []).length,
        unreadNotifications: this.extractValue(supportStatus, 'unreadNotifications', 0),
      },
      recentActivity: {
        orders: this.extractValue(recentOrders, 'orders', []).slice(0, 3),
        pointsExpiring: {
          amount: this.extractValue(loyaltyStatus, 'expiringPoints', 0),
          expiresAt: this.extractValue(loyaltyStatus, 'expiresAt', null),
        },
      },
      quickActions: {
        availableCoupons: this.extractValue(activeCoupons, 'coupons', []).slice(0, 2),
        recommendations: this.extractValue(recommendations, 'recommendations', []).slice(0, 4),
      },
      profile: {
        name: this.extractValue(userProfile, 'name', 'Customer'),
        loyaltyTier: this.extractValue(loyaltyStatus, 'tier', 'BRONZE'),
        memberSince: this.extractValue(userProfile, 'preferences', {}).memberSince || null,
      },
      lastUpdated: new Date().toISOString(),
    };

    // Cache dashboard data
    await this.cacheRepository.storeSnapshot(cacheKey, dashboard, 'dashboard', 120);

    return dashboard;
  }

  /**
   * Calculate personalization score for products
   */
  private calculatePersonalizationScore(
    product: any,
    userPreferences: any,
    recommendations: any[],
  ): number {
    let score = 0;

    // Base score from category preferences
    if (userPreferences.favoriteCategories?.includes(product.category)) {
      score += 0.3;
    }

    // Score from price range preferences
    if (userPreferences.priceRange) {
      const { min, max } = userPreferences.priceRange;
      if (product.price >= min && product.price <= max) {
        score += 0.2;
      }
    }

    // Score from AI recommendations
    const recommendation = recommendations.find(rec => rec.id === product.id);
    if (recommendation) {
      score += recommendation.score * 0.5;
    }

    // Score from ratings alignment
    if (product.rating && userPreferences.minRating) {
      if (product.rating >= userPreferences.minRating) {
        score += 0.1;
      }
    }

    return Math.min(1.0, score);
  }
}
