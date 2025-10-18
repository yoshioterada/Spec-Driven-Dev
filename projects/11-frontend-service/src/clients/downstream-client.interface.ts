/**
 * Downstream Service Client Interfaces
 * Defines contracts for all downstream microservice integrations
 * As specified in Section 4 of the design document
 */

/**
 * Authentication Service Client
 * Handles session validation and token introspection
 */
export interface IAuthenticationClient {
  validateSession(userId: string): Promise<{
    valid: boolean;
    expiresAt: Date;
    roles: string[];
    scopes: string[];
  }>;

  revokeSession(userId: string, reason: string): Promise<void>;
}

/**
 * Sales Management Service Client
 * Provides order history and transaction data
 */
export interface ISalesClient {
  getOrderHistory(
    userId: string,
    cursor?: string,
    limit?: number,
  ): Promise<{
    orders: Array<{
      id: string;
      date: string;
      total: number;
      status: string;
      items: Array<{ sku: string; quantity: number; price: number }>;
    }>;
    pagination: {
      cursor: string | null;
      hasMore: boolean;
      total: number;
    };
  }>;

  getOrderDetails(orderId: string): Promise<any>;
}

/**
 * Loyalty Service Client
 * Manages points balance and tier information
 */
export interface ILoyaltyClient {
  getPointsBalance(userId: string): Promise<{
    points: number;
    tier: string;
    expiringPoints: number;
    expiresAt: Date | null;
  }>;

  getPointsHistory(userId: string, limit?: number): Promise<any>;
}

/**
 * Coupon Service Client
 * Retrieves eligible coupons for users
 */
export interface ICouponClient {
  getEligibleCoupons(userId: string): Promise<{
    coupons: Array<{
      code: string;
      discount: number;
      expiresAt: Date;
      minPurchase?: number;
      description: string;
    }>;
  }>;

  validateCoupon(code: string, userId: string): Promise<{
    valid: boolean;
    discount: number;
  }>;
}

/**
 * AI Advise Service Client
 * Provides personalized recommendations
 */
export interface IAIAdviseClient {
  getRecommendations(
    userId: string,
    context: { locale?: string; persona?: string },
  ): Promise<{
    recommendations: Array<{
      id: string;
      title: string;
      price: number;
      score: number;
      reason?: string;
    }>;
  }>;
}

/**
 * Support Service Client
 * Manages support cases and notifications
 */
export interface ISupportClient {
  getBadgeCounts(userId: string): Promise<{
    unreadNotifications: number;
    openCases: number;
    pendingReturns: number;
  }>;

  getCaseQueues(): Promise<{
    queues: Array<{
      status: string;
      count: number;
      avgWaitTime: string;
    }>;
    sla: {
      met: number;
      breached: number;
    };
  }>;
}

/**
 * Inventory Service Client
 * Provides stock levels and reservation data
 */
export interface IInventoryClient {
  getInventoryAlerts(): Promise<{
    alerts: Array<{
      type: string;
      severity: string;
      itemId: string;
      itemName: string;
      currentStock?: number;
      threshold?: number;
      reservationId?: string;
      expiresIn?: string;
    }>;
  }>;

  getStockLevel(sku: string): Promise<{
    available: number;
    reserved: number;
    incoming: number;
  }>;
}

/**
 * User Management Service Client
 * Accesses user profile and preferences
 */
export interface IUserClient {
  getProfile(userId: string): Promise<{
    userId: string;
    name: string;
    email: string;
    roles: string[];
    preferences: Record<string, any>;
  }>;

  updatePreferences(userId: string, preferences: Record<string, any>): Promise<void>;
}
