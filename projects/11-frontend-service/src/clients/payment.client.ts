import { Injectable, Logger, Inject } from '@nestjs/common';
import { HttpService } from '@nestjs/axios';
import { ConfigService } from '@nestjs/config';
import { firstValueFrom } from 'rxjs';
import { IPaymentClient } from './downstream-client.interface';
import { RESILIENCE_SERVICE_TOKEN } from './downstream-client.tokens';
import { IResilienceService } from '../resilience/resilience.interface';

/**
 * Payment Service Client Implementation
 * Handles payment authorization, capture, and refund operations
 * As specified in Section 4 of the design document
 */
@Injectable()
export class PaymentClient implements IPaymentClient {
  private readonly logger = new Logger(PaymentClient.name);
  private readonly baseUrl: string;
  private readonly serviceName = 'payment-service';

  constructor(
    private readonly httpService: HttpService,
    private readonly configService: ConfigService,
    @Inject(RESILIENCE_SERVICE_TOKEN)
    private readonly resilienceService: IResilienceService,
  ) {
    this.baseUrl = this.configService.get<string>('PAYMENT_SERVICE_URL') || 'http://localhost:8005';
  }

  /**
   * Authorize payment for an order
   */
  async authorizePayment(paymentRequest: {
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
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'authorizePayment',
      async () => {
        this.logger.log(`Authorizing payment for order ${paymentRequest.orderId}, amount: ${paymentRequest.amount}`);

        const response = await firstValueFrom(
          this.httpService.post(`${this.baseUrl}/api/v1/payments/authorize`, paymentRequest, {
            timeout: 5000, // Payment operations need strict timeout
            headers: {
              'Content-Type': 'application/json',
              'Idempotency-Key': `auth_${paymentRequest.orderId}_${Date.now()}`,
            },
          }),
        );

        const data = response.data;
        
        return {
          authorizationId: data.authorizationId,
          status: data.status,
          amount: data.amount,
          currency: data.currency,
          expiresAt: new Date(data.expiresAt),
          paymentMethod: data.paymentMethod,
          transactionId: data.transactionId,
          declineReason: data.declineReason,
          riskScore: data.riskScore,
        };
      },
      {
        // Fallback for payment authorization failure
        fallback: () => ({
          authorizationId: 'fallback-auth-id',
          status: 'FAILED',
          amount: 0,
          currency: 'USD',
          expiresAt: new Date(Date.now() + 15 * 60 * 1000),
          paymentMethod: 'CREDIT_CARD',
          transactionId: 'fallback-txn-id',
          declineReason: 'Service temporarily unavailable',
          riskScore: 0,
        }),
      },
    );
  }

  /**
   * Capture authorized payment
   */
  async capturePayment(captureRequest: {
    authorizationId: string;
    amount?: number; // For partial captures
    metadata?: Record<string, any>;
  }): Promise<{
    captureId: string;
    status: 'CAPTURED' | 'FAILED' | 'PENDING';
    amount: number;
    currency: string;
    capturedAt: Date;
    fees?: number;
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'capturePayment',
      async () => {
        this.logger.log(`Capturing payment for authorization ${captureRequest.authorizationId}`);

        const response = await firstValueFrom(
          this.httpService.post(
            `${this.baseUrl}/api/v1/payments/${captureRequest.authorizationId}/capture`,
            {
              amount: captureRequest.amount,
              metadata: captureRequest.metadata,
            },
            {
              timeout: 5000,
              headers: {
                'Content-Type': 'application/json',
                'Idempotency-Key': `capture_${captureRequest.authorizationId}_${Date.now()}`,
              },
            },
          ),
        );

        const data = response.data;
        
        return {
          captureId: data.captureId,
          status: data.status,
          amount: data.amount,
          currency: data.currency,
          capturedAt: new Date(data.capturedAt),
          fees: data.fees,
        };
      },
      {
        fallback: () => ({
          captureId: 'fallback-capture-id',
          status: 'FAILED',
          amount: 0,
          currency: 'USD',
          capturedAt: new Date(),
          fees: 0,
        }),
      },
    );
  }

  /**
   * Refund captured payment
   */
  async refundPayment(refundRequest: {
    captureId: string;
    amount?: number; // For partial refunds
    reason: string;
    metadata?: Record<string, any>;
  }): Promise<{
    refundId: string;
    status: 'REFUNDED' | 'FAILED' | 'PENDING';
    amount: number;
    currency: string;
    refundedAt: Date;
    reason: string;
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'refundPayment',
      async () => {
        this.logger.log(`Processing refund for capture ${refundRequest.captureId}, amount: ${refundRequest.amount}`);

        const response = await firstValueFrom(
          this.httpService.post(
            `${this.baseUrl}/api/v1/payments/${refundRequest.captureId}/refund`,
            {
              amount: refundRequest.amount,
              reason: refundRequest.reason,
              metadata: refundRequest.metadata,
            },
            {
              timeout: 5000,
              headers: {
                'Content-Type': 'application/json',
                'Idempotency-Key': `refund_${refundRequest.captureId}_${Date.now()}`,
              },
            },
          ),
        );

        const data = response.data;
        
        return {
          refundId: data.refundId,
          status: data.status,
          amount: data.amount,
          currency: data.currency,
          refundedAt: new Date(data.refundedAt),
          reason: data.reason,
        };
      },
      {
        fallback: () => ({
          refundId: `fallback_refund_${refundRequest.captureId}`,
          status: 'FAILED' as const,
          amount: refundRequest.amount || 0,
          currency: 'USD',
          refundedAt: new Date(),
          reason: refundRequest.reason,
        }),
      },
    );
  }

  /**
   * Get payment status and details
   */
  async getPaymentStatus(paymentId: string): Promise<{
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
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'getPaymentStatus',
      async () => {
        this.logger.log(`Getting payment status for ${paymentId}`);

        const response = await firstValueFrom(
          this.httpService.get(`${this.baseUrl}/api/v1/payments/${paymentId}`, {
            timeout: 3000,
          }),
        );

        const data = response.data;
        
        return {
          paymentId: data.paymentId,
          status: data.status,
          amount: data.amount,
          currency: data.currency,
          paymentMethod: data.paymentMethod,
          createdAt: new Date(data.createdAt),
          updatedAt: new Date(data.updatedAt),
          captures: data.captures?.map((capture: any) => ({
            captureId: capture.captureId,
            amount: capture.amount,
            capturedAt: new Date(capture.capturedAt),
          })),
          refunds: data.refunds?.map((refund: any) => ({
            refundId: refund.refundId,
            amount: refund.amount,
            refundedAt: new Date(refund.refundedAt),
            reason: refund.reason,
          })),
        };
      },
      {
        fallback: () => ({
          paymentId,
          status: 'FAILED',
          amount: 0,
          currency: 'USD',
          paymentMethod: 'UNKNOWN',
          createdAt: new Date(),
          updatedAt: new Date(),
          captures: [],
          refunds: [],
        }),
      },
    );
  }

  /**
   * Get payment methods for customer
   */
  async getPaymentMethods(customerId: string): Promise<{
    paymentMethods: Array<{
      id: string;
      type: 'CREDIT_CARD' | 'BANK_ACCOUNT' | 'PAYPAL';
      isDefault: boolean;
      displayName: string;
      lastUsed?: Date;
      expiresAt?: Date;
      metadata?: Record<string, any>;
    }>;
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'getPaymentMethods',
      async () => {
        this.logger.log(`Getting payment methods for customer ${customerId}`);

        const response = await firstValueFrom(
          this.httpService.get(`${this.baseUrl}/api/v1/customers/${customerId}/payment-methods`, {
            timeout: 3000,
          }),
        );

        const data = response.data;
        
        return {
          paymentMethods: data.paymentMethods.map((method: any) => ({
            id: method.id,
            type: method.type,
            isDefault: method.isDefault,
            displayName: method.displayName,
            lastUsed: method.lastUsed ? new Date(method.lastUsed) : undefined,
            expiresAt: method.expiresAt ? new Date(method.expiresAt) : undefined,
            metadata: method.metadata,
          })),
        };
      },
      {
        fallback: () => ({
          paymentMethods: [],
        }),
      },
    );
  }

  /**
   * Validate payment method for customer
   */
  async validatePaymentMethod(customerId: string, paymentMethodId: string): Promise<{
    valid: boolean;
    reason?: string;
    expiresAt?: Date;
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'validatePaymentMethod',
      async () => {
        this.logger.log(`Validating payment method ${paymentMethodId} for customer ${customerId}`);

        const response = await firstValueFrom(
          this.httpService.post(
            `${this.baseUrl}/api/v1/customers/${customerId}/payment-methods/${paymentMethodId}/validate`,
            {},
            {
              timeout: 3000,
            },
          ),
        );

        const data = response.data;
        
        return {
          valid: data.valid,
          reason: data.reason,
          expiresAt: data.expiresAt ? new Date(data.expiresAt) : undefined,
        };
      },
      {
        fallback: () => ({
          valid: false,
          reason: 'Validation service unavailable',
          expiresAt: undefined,
        }),
      },
    );
  }
}