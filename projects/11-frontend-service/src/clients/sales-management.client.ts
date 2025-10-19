import { Injectable, Logger, Inject } from '@nestjs/common';
import { HttpService } from '@nestjs/axios';
import { ConfigService } from '@nestjs/config';
import { firstValueFrom } from 'rxjs';
import { ISalesClient } from './downstream-client.interface';
import { RESILIENCE_SERVICE_TOKEN } from './downstream-client.tokens';
import { IResilienceService } from '../resilience/resilience.interface';

/**
 * Sales Management Service Client Implementation
 * Handles order history, order details, and order status operations
 * As specified in Section 4 of the design document
 */
@Injectable()
export class SalesClient implements ISalesClient {
  private readonly logger = new Logger(SalesClient.name);
  private readonly baseUrl: string;
  private readonly serviceName = 'sales-management-service';

  constructor(
    private readonly httpService: HttpService,
    private readonly configService: ConfigService,
    @Inject(RESILIENCE_SERVICE_TOKEN)
    private readonly resilienceService: IResilienceService,
  ) {
    this.baseUrl = this.configService.get<string>('SALES_SERVICE_URL') || 'http://localhost:8004';
  }

  /**
   * Get order history for a customer with pagination
   */
  async getOrderHistory(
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
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'getOrderHistory',
      async () => {
        this.logger.log(`Getting order history for user ${userId}, cursor: ${cursor}, limit: ${limit}`);

        const params = new URLSearchParams();
        if (cursor) params.set('cursor', cursor);
        if (limit) params.set('limit', limit.toString());

        const response = await firstValueFrom(
          this.httpService.get(
            `${this.baseUrl}/api/v1/customers/${userId}/orders?${params.toString()}`,
            {
              timeout: 5000,
              headers: {
                'Accept': 'application/json',
              },
            },
          ),
        );

        const data = response.data;
        
        return {
          orders: data.orders.map((order: any) => ({
            id: order.id,
            date: order.date,
            total: order.total,
            status: order.status,
            items: order.items.map((item: any) => ({
              sku: item.sku,
              quantity: item.quantity,
              price: item.price,
            })),
          })),
          pagination: {
            cursor: data.pagination.cursor,
            hasMore: data.pagination.hasMore,
            total: data.pagination.total,
          },
        };
      },
      {
        fallback: () => ({
          orders: [],
          pagination: {
            cursor: null,
            hasMore: false,
            total: 0,
          },
        }),
      },
    );
  }

  /**
   * Get detailed information about a specific order
   */
  async getOrderDetails(orderId: string): Promise<{
    id: string;
    customerId: string;
    status: 'PENDING' | 'CONFIRMED' | 'PROCESSING' | 'SHIPPED' | 'DELIVERED' | 'CANCELLED' | 'RETURNED';
    orderDate: Date;
    total: number;
    currency: string;
    items: Array<{
      sku: string;
      productName: string;
      quantity: number;
      unitPrice: number;
      totalPrice: number;
      status: 'PENDING' | 'CONFIRMED' | 'SHIPPED' | 'DELIVERED' | 'CANCELLED';
    }>;
    shippingAddress: {
      name: string;
      addressLine1: string;
      addressLine2?: string;
      city: string;
      state: string;
      postalCode: string;
      country: string;
    };
    billingAddress: {
      name: string;
      addressLine1: string;
      addressLine2?: string;
      city: string;
      state: string;
      postalCode: string;
      country: string;
    };
    paymentInfo: {
      method: string;
      status: 'PENDING' | 'AUTHORIZED' | 'CAPTURED' | 'FAILED' | 'REFUNDED';
      transactionId?: string;
    };
    shippingInfo?: {
      carrier: string;
      trackingNumber: string;
      estimatedDelivery: Date;
      actualDelivery?: Date;
    };
    timeline: Array<{
      status: string;
      timestamp: Date;
      notes?: string;
    }>;
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'getOrderDetails',
      async () => {
        this.logger.log(`Getting order details for order ${orderId}`);

        const response = await firstValueFrom(
          this.httpService.get(`${this.baseUrl}/api/v1/orders/${orderId}`, {
            timeout: 5000,
            headers: {
              'Accept': 'application/json',
            },
          }),
        );

        const data = response.data;
        
        return {
          id: data.id,
          customerId: data.customerId,
          status: data.status,
          orderDate: new Date(data.orderDate),
          total: data.total,
          currency: data.currency,
          items: data.items.map((item: any) => ({
            sku: item.sku,
            productName: item.productName,
            quantity: item.quantity,
            unitPrice: item.unitPrice,
            totalPrice: item.totalPrice,
            status: item.status,
          })),
          shippingAddress: data.shippingAddress,
          billingAddress: data.billingAddress,
          paymentInfo: data.paymentInfo,
          shippingInfo: data.shippingInfo ? {
            ...data.shippingInfo,
            estimatedDelivery: new Date(data.shippingInfo.estimatedDelivery),
            actualDelivery: data.shippingInfo.actualDelivery
              ? new Date(data.shippingInfo.actualDelivery)
              : undefined,
          } : undefined,
          timeline: data.timeline.map((event: any) => ({
            status: event.status,
            timestamp: new Date(event.timestamp),
            notes: event.notes,
          })),
        };
      },
      {
        fallback: () => ({
          id: orderId,
          customerId: 'unknown',
          status: 'PENDING' as const,
          orderDate: new Date(),
          total: 0,
          currency: 'USD',
          items: [],
          shippingAddress: {
            name: 'Not Available',
            addressLine1: 'Service Unavailable',
            city: 'Unknown',
            state: 'Unknown',
            postalCode: '00000',
            country: 'Unknown',
          },
          billingAddress: {
            name: 'Not Available',
            addressLine1: 'Service Unavailable',
            city: 'Unknown',
            state: 'Unknown',
            postalCode: '00000',
            country: 'Unknown',
          },
          paymentInfo: {
            method: 'Unknown',
            status: 'PENDING' as const,
          },
          shippingInfo: undefined,
          timeline: [],
        }),
      },
    );
  }

  /**
   * Create a new order
   */
  async createOrder(orderRequest: {
    customerId: string;
    items: Array<{
      sku: string;
      quantity: number;
      unitPrice: number;
    }>;
    shippingAddress: any;
    billingAddress: any;
    paymentMethodId: string;
    couponCode?: string;
    loyaltyPointsToUse?: number;
  }): Promise<{
    orderId: string;
    status: 'CREATED' | 'FAILED';
    total: number;
    currency: string;
    estimatedDelivery?: Date;
    reservationIds: string[];
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'createOrder',
      async () => {
        this.logger.log(`Creating order for customer ${orderRequest.customerId}`);

        const response = await firstValueFrom(
          this.httpService.post(`${this.baseUrl}/api/v1/orders`, orderRequest, {
            timeout: 10000, // Order creation can take longer
            headers: {
              'Content-Type': 'application/json',
              'Idempotency-Key': `order_${orderRequest.customerId}_${Date.now()}`,
            },
          }),
        );

        const data = response.data;
        
        return {
          orderId: data.orderId,
          status: data.status,
          total: data.total,
          currency: data.currency,
          estimatedDelivery: data.estimatedDelivery ? new Date(data.estimatedDelivery) : undefined,
          reservationIds: data.reservationIds || [],
        };
      },
      {
        fallback: () => ({
          orderId: `fallback_${orderRequest.customerId}_${Date.now()}`,
          status: 'FAILED' as const,
          total: 0,
          currency: 'USD',
          estimatedDelivery: undefined,
          reservationIds: [],
        }),
      },
    );
  }

  /**
   * Cancel an order
   */
  async cancelOrder(orderId: string, reason: string): Promise<{
    success: boolean;
    status: string;
    refundAmount?: number;
    refundId?: string;
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'cancelOrder',
      async () => {
        this.logger.log(`Cancelling order ${orderId}, reason: ${reason}`);

        const response = await firstValueFrom(
          this.httpService.post(
            `${this.baseUrl}/api/v1/orders/${orderId}/cancel`,
            { reason },
            {
              timeout: 5000,
              headers: {
                'Content-Type': 'application/json',
              },
            },
          ),
        );

        const data = response.data;
        
        return {
          success: data.success,
          status: data.status,
          refundAmount: data.refundAmount,
          refundId: data.refundId,
        };
      },
      {
        fallback: () => ({
          success: false,
          status: 'FAILED',
          refundAmount: undefined,
          refundId: undefined,
        }),
      },
    );
  }

  /**
   * Update order shipping address
   */
  async updateShippingAddress(orderId: string, shippingAddress: any): Promise<{
    success: boolean;
    message?: string;
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'updateShippingAddress',
      async () => {
        this.logger.log(`Updating shipping address for order ${orderId}`);

        const response = await firstValueFrom(
          this.httpService.put(
            `${this.baseUrl}/api/v1/orders/${orderId}/shipping-address`,
            { shippingAddress },
            {
              timeout: 5000,
              headers: {
                'Content-Type': 'application/json',
              },
            },
          ),
        );

        const data = response.data;
        
        return {
          success: data.success,
          message: data.message,
        };
      },
      {
        fallback: () => ({
          success: false,
          message: 'Service temporarily unavailable',
        }),
      },
    );
  }

  /**
   * Get order statistics for customer
   */
  async getOrderStatistics(customerId: string): Promise<{
    totalOrders: number;
    totalSpent: number;
    currency: string;
    averageOrderValue: number;
    topCategories: Array<{
      category: string;
      orderCount: number;
      totalSpent: number;
    }>;
    recentOrdersCount: number;
    returnRate: number;
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'getOrderStatistics',
      async () => {
        this.logger.log(`Getting order statistics for customer ${customerId}`);

        const response = await firstValueFrom(
          this.httpService.get(`${this.baseUrl}/api/v1/customers/${customerId}/statistics`, {
            timeout: 5000,
            headers: {
              'Accept': 'application/json',
            },
          }),
        );

        const data = response.data;
        
        return {
          totalOrders: data.totalOrders,
          totalSpent: data.totalSpent,
          currency: data.currency,
          averageOrderValue: data.averageOrderValue,
          topCategories: data.topCategories,
          recentOrdersCount: data.recentOrdersCount,
          returnRate: data.returnRate,
        };
      },
      {
        fallback: () => ({
          totalOrders: 0,
          totalSpent: 0,
          currency: 'USD',
          averageOrderValue: 0,
          topCategories: [],
          recentOrdersCount: 0,
          returnRate: 0,
        }),
      },
    );
  }
}