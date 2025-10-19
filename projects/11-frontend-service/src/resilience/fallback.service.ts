import { Injectable, Logger } from '@nestjs/common';
import { EdgeCacheRepository } from '../cache/edge-cache.repository';

export interface FallbackOptions {
  useCachedSnapshot?: boolean;
  useSkeletonResponse?: boolean;
  markAsStale?: boolean;
}

export interface FallbackResult<T> {
  data: T;
  fallback: boolean;
  source: 'live' | 'cache' | 'skeleton';
  stale?: boolean;
  error?: string;
}

/**
 * Fallback Service
 * Implements fallback strategies as specified in Section 10 of the design document
 * Returns cached snapshots or skeleton payloads when live data is unavailable
 */
@Injectable()
export class FallbackService {
  private readonly logger = new Logger(FallbackService.name);

  constructor(private readonly cacheRepository: EdgeCacheRepository) {}

  /**
   * Execute function with fallback strategy
   */
  async executeWithFallback<T>(
    fn: () => Promise<T>,
    cacheKey: string,
    options: FallbackOptions = {},
  ): Promise<FallbackResult<T>> {
    try {
      // Try to execute the live function
      const result = await fn();
      
      // Store in cache for future fallback
      if (options.useCachedSnapshot && cacheKey) {
        await this.cacheRepository.storeSnapshot(cacheKey, result, 'fallback', 300); // 5 min TTL
      }

      return {
        data: result,
        fallback: false,
        source: 'live',
      };
    } catch (error) {
      this.logger.warn(`Live execution failed, attempting fallback: ${error.message}`);

      // Try cached snapshot first
      if (options.useCachedSnapshot && cacheKey) {
        const cached = await this.cacheRepository.getSnapshot(cacheKey);
        if (cached) {
          this.logger.log(`Returning cached snapshot for ${cacheKey}`);
          return {
            data: cached.payload as T,
            fallback: true,
            source: 'cache',
            stale: options.markAsStale,
            error: error.message,
          };
        }
      }

      // Fall back to skeleton if enabled
      if (options.useSkeletonResponse) {
        this.logger.log(`Returning skeleton response for ${cacheKey}`);
        return {
          data: this.getSkeletonResponse() as T,
          fallback: true,
          source: 'skeleton',
          error: error.message,
        };
      }

      // No fallback available, rethrow
      throw error;
    }
  }

  /**
   * Get skeleton response (minimal safe response)
   */
  private getSkeletonResponse(): any {
    return {
      message: 'Service temporarily unavailable',
      fallback: true,
      data: null,
    };
  }

  /**
   * Create customer home skeleton
   */
  getCustomerHomeSkeleton(): any {
    return {
      userId: null,
      recommendations: [],
      recentOrders: [],
      loyaltyPoints: 0,
      activeCoupons: [],
      fallback: true,
      message: 'Loading your personalized experience...',
    };
  }

  /**
   * Create admin dashboard skeleton
   */
  getAdminDashboardSkeleton(): any {
    return {
      kpis: {
        totalOrders: 0,
        activeUsers: 0,
        conversionRate: 0,
      },
      alerts: [],
      fallback: true,
      message: 'Loading dashboard metrics...',
    };
  }

  /**
   * Get user profile fallback
   */
  getUserProfileFallback(userId: string): any {
    return {
      userId,
      name: 'User',
      email: 'user@example.com',
      roles: ['customer'],
      preferences: {},
      fallback: true,
      message: 'Using cached profile data',
    };
  }

  /**
   * Check if response is from fallback
   */
  isFallbackResponse(response: any): boolean {
    return response && response.fallback === true;
  }
}
