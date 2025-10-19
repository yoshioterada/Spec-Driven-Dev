import { Injectable, Logger } from '@nestjs/common';
import {
  IAuthenticationClient,
  ISalesClient,
  ILoyaltyClient,
  ICouponClient,
  IAIAdviseClient,
  ISupportClient,
  IInventoryClient,
  IUserClient,
} from './downstream-client.interface';

/**
 * Mock Implementation of Downstream Service Clients
 * Returns realistic mock data until real services are deployed
 * This can be replaced with HttpDownstreamClients when services are available
 */

@Injectable()
export class MockAuthenticationClient implements IAuthenticationClient {
  private readonly logger = new Logger(MockAuthenticationClient.name);

  async validateSession(userId: string) {
    this.logger.debug(`[MOCK] Validating session for user: ${userId}`);
    return {
      valid: true,
      expiresAt: new Date(Date.now() + 30 * 60 * 1000), // 30 minutes
      roles: ['customer'],
      scopes: ['read:profile', 'write:orders'],
    };
  }

  async revokeSession(userId: string, reason: string) {
    this.logger.log(`[MOCK] Revoking session for user ${userId}: ${reason}`);
  }
}

@Injectable()
export class MockSalesClient implements ISalesClient {
  private readonly logger = new Logger(MockSalesClient.name);

  async getOrderHistory(userId: string, cursor?: string, limit: number = 10) {
    this.logger.debug(`[MOCK] Fetching order history for user: ${userId}`);
    return {
      orders: [
        {
          id: 'ORD-2025-001',
          date: new Date(Date.now() - 7 * 24 * 60 * 60 * 1000).toISOString(),
          total: 599.99,
          status: 'DELIVERED',
          items: [
            { sku: 'SKI-JACKET-001', quantity: 1, price: 299.99 },
            { sku: 'SKI-GOGGLES-001', quantity: 2, price: 150.0 },
          ],
        },
        {
          id: 'ORD-2025-002',
          date: new Date(Date.now() - 14 * 24 * 60 * 60 * 1000).toISOString(),
          total: 899.99,
          status: 'IN_TRANSIT',
          items: [{ sku: 'SKI-BOOTS-PRO', quantity: 1, price: 899.99 }],
        },
      ],
      pagination: {
        cursor: null,
        hasMore: false,
        total: 2,
      },
    };
  }

  async getOrderDetails(orderId: string) {
    this.logger.debug(`[MOCK] Fetching order details: ${orderId}`);
    return {
      id: orderId,
      status: 'DELIVERED',
      total: 599.99,
    };
  }
}

@Injectable()
export class MockLoyaltyClient implements ILoyaltyClient {
  private readonly logger = new Logger(MockLoyaltyClient.name);

  async getPointsBalance(userId: string) {
    this.logger.debug(`[MOCK] Fetching points balance for user: ${userId}`);
    return {
      points: 1250,
      tier: 'SILVER',
      expiringPoints: 200,
      expiresAt: new Date(Date.now() + 90 * 24 * 60 * 60 * 1000), // 90 days
    };
  }

  async getPointsHistory(userId: string, limit: number = 10) {
    this.logger.debug(`[MOCK] Fetching points history for user: ${userId}`);
    return {
      transactions: [
        { date: new Date().toISOString(), points: 100, type: 'EARNED', description: 'Purchase' },
      ],
    };
  }
}

@Injectable()
export class MockCouponClient implements ICouponClient {
  private readonly logger = new Logger(MockCouponClient.name);

  async getEligibleCoupons(userId: string) {
    this.logger.debug(`[MOCK] Fetching eligible coupons for user: ${userId}`);
    return {
      coupons: [
        {
          code: 'WINTER20',
          discount: 0.2,
          expiresAt: new Date(Date.now() + 30 * 24 * 60 * 60 * 1000),
          minPurchase: 100,
          description: '20% off winter gear',
        },
        {
          code: 'FREESHIP',
          discount: 0,
          expiresAt: new Date(Date.now() + 14 * 24 * 60 * 60 * 1000),
          description: 'Free shipping on orders over $50',
        },
      ],
    };
  }

  async validateCoupon(code: string, userId: string) {
    this.logger.debug(`[MOCK] Validating coupon ${code} for user: ${userId}`);
    return {
      valid: code === 'WINTER20',
      discount: 0.2,
    };
  }
}

@Injectable()
export class MockAIAdviseClient implements IAIAdviseClient {
  private readonly logger = new Logger(MockAIAdviseClient.name);

  async getRecommendations(userId: string, context: { locale?: string; persona?: string }) {
    this.logger.debug(`[MOCK] Fetching recommendations for user: ${userId}`);
    return {
      recommendations: [
        {
          id: 'PROD-001',
          title: 'Premium Ski Jacket - Winter Collection',
          price: 299.99,
          score: 0.95,
          reason: 'Based on your recent purchases',
        },
        {
          id: 'PROD-002',
          title: 'Professional Ski Goggles',
          price: 149.99,
          score: 0.88,
          reason: 'Frequently bought together',
        },
        {
          id: 'PROD-003',
          title: 'Thermal Ski Gloves',
          price: 79.99,
          score: 0.82,
          reason: 'Trending in your area',
        },
      ],
    };
  }
}

@Injectable()
export class MockSupportClient implements ISupportClient {
  private readonly logger = new Logger(MockSupportClient.name);

  async getBadgeCounts(userId: string) {
    this.logger.debug(`[MOCK] Fetching badge counts for user: ${userId}`);
    return {
      unreadNotifications: 3,
      openCases: 1,
      pendingReturns: 0,
    };
  }

  async getCaseQueues() {
    this.logger.debug(`[MOCK] Fetching case queues`);
    return {
      queues: [
        { status: 'NEW', count: 8, avgWaitTime: '2.5h' },
        { status: 'IN_PROGRESS', count: 12, avgWaitTime: '4.2h' },
        { status: 'PENDING_CUSTOMER', count: 5, avgWaitTime: '12.5h' },
      ],
      sla: {
        met: 87,
        breached: 3,
      },
    };
  }
}

@Injectable()
export class MockInventoryClient implements IInventoryClient {
  private readonly logger = new Logger(MockInventoryClient.name);

  async reserveStock(sku: string, quantity: number, customerId: string, ttlMinutes?: number) {
    this.logger.debug(`[MOCK] Reserving stock: ${sku}, quantity: ${quantity}, customer: ${customerId}`);
    return {
      reservationId: `mock-reservation-${Date.now()}`,
      reserved: true,
      expiresAt: new Date(Date.now() + (ttlMinutes || 15) * 60 * 1000),
      message: 'Stock reserved successfully',
    };
  }

  async confirmReservation(reservationId: string) {
    this.logger.debug(`[MOCK] Confirming reservation: ${reservationId}`);
    return {
      confirmed: true,
      reservationId,
    };
  }

  async releaseReservation(reservationId: string) {
    this.logger.debug(`[MOCK] Releasing reservation: ${reservationId}`);
    return {
      released: true,
      reservationId,
    };
  }

  async getReservationStatus(reservationId: string) {
    this.logger.debug(`[MOCK] Getting reservation status: ${reservationId}`);
    return {
      status: 'ACTIVE' as const,
      expiresAt: new Date(Date.now() + 10 * 60 * 1000),
      sku: 'mock-sku',
      quantity: 1,
    };
  }

  async getInventoryAlerts() {
    this.logger.debug(`[MOCK] Fetching inventory alerts`);
    return {
      alerts: [
        {
          type: 'LOW_STOCK',
          severity: 'WARNING',
          itemId: 'SKI-001',
          itemName: 'Winter Ski Jacket',
          currentStock: 5,
          threshold: 10,
        },
        {
          type: 'RESERVATION_EXPIRING',
          severity: 'INFO',
          reservationId: 'RES-123',
          itemId: 'SKI-BOOTS-PRO',
          itemName: 'Professional Ski Boots',
          expiresIn: '15m',
        },
      ],
    };
  }

  async getStockLevel(sku: string) {
    this.logger.debug(`[MOCK] Fetching stock level for SKU: ${sku}`);
    return {
      available: 42,
      reserved: 8,
      incoming: 100,
    };
  }

  async getAvailability(filters?: {
    sku?: string;
    warehouseId?: string;
    channel?: string;
    page?: number;
    size?: number;
  }) {
    this.logger.debug(`[MOCK] Fetching availability data with filters: ${JSON.stringify(filters)}`);
    
    const mockData = [
      {
        sku: 'ROX-HA-GS-2024',
        warehouseId: 'WH-TOKYO-01',
        channel: 'online',
        availableQuantity: 5,
        safetyStock: 2,
        discontinued: false,
        snapshotTime: new Date().toISOString(),
      },
      {
        sku: 'ATO-X9-GS-2024',
        warehouseId: 'WH-TOKYO-01',
        channel: 'online',
        availableQuantity: 8,
        safetyStock: 3,
        discontinued: false,
        snapshotTime: new Date().toISOString(),
      },
      {
        sku: 'ATO-RG9-SL-2024',
        warehouseId: 'WH-TOKYO-01',
        channel: 'online',
        availableQuantity: 3,
        safetyStock: 2,
        discontinued: false,
        snapshotTime: new Date().toISOString(),
      },
    ];

    // Apply SKU filter if provided
    const filteredData = filters?.sku 
      ? mockData.filter(item => item.sku === filters.sku)
      : mockData;

    const page = filters?.page || 0;
    const size = filters?.size || 20;
    const startIndex = page * size;
    const endIndex = startIndex + size;
    const paginatedData = filteredData.slice(startIndex, endIndex);

    return {
      data: paginatedData,
      totalElements: filteredData.length,
      totalPages: Math.ceil(filteredData.length / size),
      pageNumber: page,
      pageSize: size,
    };
  }
}

@Injectable()
export class MockUserClient implements IUserClient {
  private readonly logger = new Logger(MockUserClient.name);

  async getProfile(userId: string) {
    this.logger.debug(`[MOCK] Fetching profile for user: ${userId}`);
    return {
      userId,
      name: 'Demo User',
      email: 'demo@skishop.example.com',
      roles: ['customer'],
      preferences: {
        locale: 'en-US',
        currency: 'USD',
        notifications: {
          email: true,
          push: false,
        },
      },
    };
  }

  async updatePreferences(userId: string, preferences: Record<string, any>) {
    this.logger.log(`[MOCK] Updating preferences for user: ${userId}`);
  }
}
