import { Injectable, Logger } from '@nestjs/common';
import { ulid } from 'ulid';
import { RedisService } from '../redis/redis.service';
import { OutboxService } from '../outbox/outbox.service';


@Injectable()
export class CommonService {
  private readonly logger = new Logger(CommonService.name);

  constructor(
    private readonly redisService: RedisService,
    private readonly outboxService: OutboxService,
  ) {}

  async initiatePrefetch(
    route: string,
    persona: 'customer' | 'admin',
    authorization?: string,
  ): Promise<string> {
    const traceId = ulid();
    
    this.logger.log(`Initiating prefetch for route: ${route}, persona: ${persona}, traceId: ${traceId}`);

    // Validate route
    const supportedRoutes = [
      '/customer/home',
      '/customer/orders',
      '/customer/profile',
      '/admin/dashboard',
      '/admin/cases',
      '/admin/inventory',
    ];

    if (!supportedRoutes.includes(route)) {
      throw new Error(`Unsupported route: ${route}`);
    }

    // Store prefetch request in Redis for tracking
    const prefetchKey = `prefetch:${traceId}`;
    await this.redisService.set(prefetchKey, JSON.stringify({
      route,
      persona,
      status: 'initiated',
      timestamp: new Date().toISOString(),
      hasAuth: !!authorization,
    }), 300); // 5 minutes TTL

    // Initiate background prefetch process
    this.backgroundPrefetch(route, persona, traceId, authorization);

    // Publish prefetch event
    await this.outboxService.store('Frontend.EdgeCache.Primed', {
      route,
      persona,
      traceId,
      cacheScope: 'prefetch',
      ttl: 300,
    });

    return traceId;
  }

  private async backgroundPrefetch(
    route: string,
    persona: 'customer' | 'admin',
    traceId: string,
    authorization?: string,
  ): Promise<void> {
    try {
      // Route-specific prefetch logic
      switch (route) {
        case '/customer/home':
          await this.prefetchCustomerHome(traceId, authorization);
          break;
        case '/customer/orders':
          await this.prefetchCustomerOrders(traceId, authorization);
          break;
        case '/admin/dashboard':
          await this.prefetchAdminDashboard(traceId, authorization);
          break;
        default:
          this.logger.warn(`No specific prefetch logic for route: ${route}`);
      }

      // Update status to completed
      const prefetchKey = `prefetch:${traceId}`;
      const existing = await this.redisService.get(prefetchKey);
      if (existing) {
        const data = JSON.parse(existing);
        data.status = 'completed';
        data.completedAt = new Date().toISOString();
        await this.redisService.set(prefetchKey, JSON.stringify(data), 300);
      }

    } catch (error) {
      this.logger.error(`Prefetch failed for traceId: ${traceId}`, error);
      
      // Update status to failed
      const prefetchKey = `prefetch:${traceId}`;
      const existing = await this.redisService.get(prefetchKey);
      if (existing) {
        const data = JSON.parse(existing);
        data.status = 'failed';
        data.error = error.message;
        data.failedAt = new Date().toISOString();
        await this.redisService.set(prefetchKey, JSON.stringify(data), 300);
      }
    }
  }

  private async prefetchCustomerHome(traceId: string, authorization?: string): Promise<void> {
    this.logger.log(`Prefetching customer home data for traceId: ${traceId}`);
    
    // Cache key for customer home data
    const cacheKey = `frontend:customer:home:${traceId}`;
    
    // Mock prefetch data - would normally aggregate from multiple services
    const prefetchData = {
      recommendations: [],
      recentOrders: [],
      loyaltyPoints: 0,
      activeCoupons: [],
      popularProducts: [],
    };

    await this.redisService.set(cacheKey, JSON.stringify(prefetchData), 600); // 10 minutes
  }

  private async prefetchCustomerOrders(traceId: string, authorization?: string): Promise<void> {
    this.logger.log(`Prefetching customer orders data for traceId: ${traceId}`);
    
    const cacheKey = `frontend:customer:orders:${traceId}`;
    const prefetchData = {
      orders: [],
      pagination: { hasMore: false, total: 0 },
    };

    await this.redisService.set(cacheKey, JSON.stringify(prefetchData), 600);
  }

  private async prefetchAdminDashboard(traceId: string, authorization?: string): Promise<void> {
    this.logger.log(`Prefetching admin dashboard data for traceId: ${traceId}`);
    
    const cacheKey = `frontend:admin:dashboard:${traceId}`;
    const prefetchData = {
      kpis: {},
      alerts: [],
      recentCases: [],
    };

    await this.redisService.set(cacheKey, JSON.stringify(prefetchData), 600);
  }


}