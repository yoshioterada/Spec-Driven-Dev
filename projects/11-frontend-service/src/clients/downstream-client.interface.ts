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

  reserveStock(sku: string, quantity: number, customerId: string, ttlMinutes?: number): Promise<{
    reservationId: string;
    reserved: boolean;
    expiresAt: Date;
    message?: string;
  }>;

  confirmReservation(reservationId: string): Promise<{
    confirmed: boolean;
    message?: string;
  }>;

  releaseReservation(reservationId: string): Promise<{
    released: boolean;
    message?: string;
  }>;

  getReservationStatus(reservationId: string): Promise<{
    status: 'ACTIVE' | 'CONFIRMED' | 'RELEASED' | 'EXPIRED';
    expiresAt?: Date;
    sku?: string;
    quantity?: number;
  }>;

  getAvailability(filters?: {
    sku?: string;
    warehouseId?: string;
    channel?: string;
    page?: number;
    size?: number;
  }): Promise<{
    data: Array<{
      sku: string;
      warehouseId: string;
      channel: string;
      availableQuantity: number;
      safetyStock: number;
      discontinued: boolean;
      snapshotTime: string;
    }>;
    totalElements: number;
    totalPages: number;
    pageNumber: number;
    pageSize: number;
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

/**
 * Catalog Service Client
 * Provides product search, filtering, and category navigation
 */
export interface ICatalogClient {
  searchProducts(query: {
    searchTerm?: string;
    category?: string;
    filters?: Record<string, any>;
    sort?: string;
    page?: number;
    size?: number;
  }): Promise<{
    products: Array<{
      id: string;
      name: string;
      description: string;
      price: number;
      category: string;
      imageUrl?: string;
      availability: 'IN_STOCK' | 'OUT_OF_STOCK' | 'LIMITED';
      rating?: number;
      reviewCount?: number;
    }>;
    pagination: {
      page: number;
      size: number;
      total: number;
      hasMore: boolean;
    };
    facets?: Record<string, Array<{ value: string; count: number }>>;
  }>;

  getProductDetails(productId: string): Promise<{
    id: string;
    name: string;
    description: string;
    longDescription?: string;
    price: number;
    category: string;
    images: string[];
    specifications: Record<string, any>;
    variants?: Array<{
      id: string;
      name: string;
      price: number;
      attributes: Record<string, string>;
    }>;
    availability: 'IN_STOCK' | 'OUT_OF_STOCK' | 'LIMITED';
    rating?: number;
    reviewCount?: number;
  }>;

  getCategories(): Promise<{
    categories: Array<{
      id: string;
      name: string;
      slug: string;
      parentId?: string;
      productCount: number;
      children?: Array<{
        id: string;
        name: string;
        slug: string;
        productCount: number;
      }>;
    }>;
  }>;

  getPopularProducts(limit?: number): Promise<{
    products: Array<{
      id: string;
      name: string;
      price: number;
      imageUrl?: string;
      popularity: number;
    }>;
  }>;
}

/**
 * Payment Service Client
 * Handles payment authorization, capture, and refund operations
 */
export interface IPaymentClient {
  authorizePayment(paymentRequest: {
    orderId: string;
    amount: number;
    currency: string;
    paymentMethod: {
      type: 'CREDIT_CARD' | 'BANK_TRANSFER' | 'PAYPAL' | 'LOYALTY_POINTS';
      cardToken?: string;
      bankAccountId?: string;
      paypalToken?: string;
      pointsAmount?: number;
    };
    billingAddress?: any;
    customerId: string;
  }): Promise<{
    authorizationId: string;
    status: 'AUTHORIZED' | 'DECLINED' | 'PENDING' | 'FAILED';
    amount: number;
    currency: string;
    expiresAt: Date;
    paymentMethod: string;
    transactionId?: string;
    declineReason?: string;
    riskScore?: number;
  }>;

  capturePayment(captureRequest: {
    authorizationId: string;
    amount?: number;
    metadata?: Record<string, any>;
  }): Promise<{
    captureId: string;
    status: 'CAPTURED' | 'FAILED' | 'PENDING';
    amount: number;
    currency: string;
    capturedAt: Date;
    fees?: number;
  }>;

  refundPayment(refundRequest: {
    captureId: string;
    amount?: number;
    reason: string;
    metadata?: Record<string, any>;
  }): Promise<{
    refundId: string;
    status: 'REFUNDED' | 'FAILED' | 'PENDING';
    amount: number;
    currency: string;
    refundedAt: Date;
    reason: string;
  }>;

  getPaymentStatus(paymentId: string): Promise<{
    paymentId: string;
    status: 'AUTHORIZED' | 'CAPTURED' | 'REFUNDED' | 'FAILED' | 'EXPIRED';
    amount: number;
    currency: string;
    paymentMethod: string;
    createdAt: Date;
    updatedAt: Date;
    captures?: Array<{
      captureId: string;
      amount: number;
      capturedAt: Date;
    }>;
    refunds?: Array<{
      refundId: string;
      amount: number;
      refundedAt: Date;
      reason: string;
    }>;
  }>;

  getPaymentMethods(customerId: string): Promise<{
    paymentMethods: Array<{
      id: string;
      type: 'CREDIT_CARD' | 'BANK_ACCOUNT' | 'PAYPAL';
      isDefault: boolean;
      displayName: string;
      lastUsed?: Date;
      expiresAt?: Date;
      metadata?: Record<string, any>;
    }>;
  }>;

  validatePaymentMethod(customerId: string, paymentMethodId: string): Promise<{
    valid: boolean;
    reason?: string;
    expiresAt?: Date;
  }>;
}
