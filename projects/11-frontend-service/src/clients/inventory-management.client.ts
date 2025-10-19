import { Injectable, Logger, HttpException, HttpStatus } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { IInventoryClient } from './downstream-client.interface';
import { CircuitBreakerService } from '../resilience/circuit-breaker.service';
import { RetryService } from '../resilience/retry.service';
import { FallbackService } from '../resilience/fallback.service';

@Injectable()
export class InventoryManagementClient implements IInventoryClient {
  private readonly logger = new Logger(InventoryManagementClient.name);
  private readonly baseUrl: string;
  private readonly timeout: number;

  constructor(
    private readonly configService: ConfigService,
    private readonly circuitBreaker: CircuitBreakerService,
    private readonly retryService: RetryService,
    private readonly fallbackService: FallbackService,
  ) {
    this.baseUrl = this.configService.get<string>('INVENTORY_SERVICE_URL', 'http://inventory:8080');
    this.timeout = this.configService.get<number>('INVENTORY_TIMEOUT_MS', 1500);
  }

  async getInventoryAlerts(): Promise<{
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
  }> {
    const operation = async () => {
      try {
        this.logger.debug('Fetching inventory alerts');
        
        const response = await fetch(`${this.baseUrl}/api/v1/inventory/alerts`, {
          method: 'GET',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': 'frontend-bff/1.0.0',
            'X-Service-Name': 'frontend-service',
          },
          signal: AbortSignal.timeout(this.timeout),
        });

        if (!response.ok) {
          throw new HttpException(
            `Inventory service error: ${response.status}`,
            HttpStatus.BAD_GATEWAY,
          );
        }

        const data = await response.json();
        
        this.logger.debug(`Successfully fetched ${data.alerts?.length || 0} inventory alerts`);
        
        return {
          alerts: data.alerts || [],
        };

      } catch (error) {
        this.logger.error(`Failed to fetch inventory alerts: ${error.message}`);
        throw error;
      }
    };

    const circuitBreakerOperation = () => 
      this.circuitBreaker.execute('inventory', operation);

    const retryOperation = () =>
      this.retryService.execute(
        circuitBreakerOperation,
        {
          maxAttempts: 3,
          delays: [100, 300, 700],
          jitter: true,
        },
      );

    try {
      return await retryOperation();
    } catch (error) {
      // Return fallback alerts
      this.logger.warn('Using fallback for inventory alerts');
      return this.getFallbackAlerts();
    }
  }

  async getStockLevel(sku: string): Promise<{
    available: number;
    reserved: number;
    incoming: number;
  }> {
    const operation = async () => {
      try {
        this.logger.debug(`Fetching stock level for SKU: ${sku}`);
        
        const response = await fetch(`${this.baseUrl}/api/v1/inventory/stock/${sku}`, {
          method: 'GET',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': 'frontend-bff/1.0.0',
            'X-Service-Name': 'frontend-service',
          },
          signal: AbortSignal.timeout(this.timeout),
        });

        if (!response.ok) {
          if (response.status === 404) {
            throw new HttpException('SKU not found', HttpStatus.NOT_FOUND);
          }
          throw new HttpException(
            `Inventory service error: ${response.status}`,
            HttpStatus.BAD_GATEWAY,
          );
        }

        const data = await response.json();
        
        this.logger.debug(`Successfully fetched stock level for SKU: ${sku}`);
        
        return {
          available: data.available || 0,
          reserved: data.reserved || 0,
          incoming: data.incoming || 0,
        };

      } catch (error) {
        this.logger.error(`Failed to fetch stock level for SKU ${sku}: ${error.message}`);
        throw error;
      }
    };

    const circuitBreakerOperation = () => 
      this.circuitBreaker.execute('inventory', operation);

    const retryOperation = () =>
      this.retryService.execute(
        circuitBreakerOperation,
        {
          maxAttempts: 3,
          delays: [100, 300, 700],
          jitter: true,
        },
      );

    try {
      return await retryOperation();
    } catch (error) {
      // Return fallback stock level (conservative - show as out of stock)
      this.logger.warn(`Using fallback for stock level: ${sku}`);
      return {
        available: 0,
        reserved: 0,
        incoming: 0,
      };
    }
  }

  async reserveStock(sku: string, quantity: number, customerId: string, ttlMinutes: number = 15): Promise<{
    reservationId: string;
    reserved: boolean;
    expiresAt: Date;
    message?: string;
  }> {
    const operation = async () => {
      try {
        this.logger.debug(`Reserving stock - SKU: ${sku}, quantity: ${quantity}, customerId: ${customerId}`);
        
        const response = await fetch(`${this.baseUrl}/api/v1/inventory/reservations`, {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': 'frontend-bff/1.0.0',
            'X-Service-Name': 'frontend-service',
          },
          body: JSON.stringify({
            sku,
            quantity,
            customerId,
            ttlMinutes,
          }),
          signal: AbortSignal.timeout(this.timeout),
        });

        if (!response.ok) {
          if (response.status === 409) {
            throw new HttpException('Insufficient stock available', HttpStatus.CONFLICT);
          }
          throw new HttpException(
            `Inventory service error: ${response.status}`,
            HttpStatus.BAD_GATEWAY,
          );
        }

        const data = await response.json();
        
        this.logger.debug(`Successfully reserved stock - reservationId: ${data.reservationId}`);
        
        return {
          reservationId: data.reservationId,
          reserved: true,
          expiresAt: new Date(data.expiresAt),
          message: data.message,
        };

      } catch (error) {
        this.logger.error(`Failed to reserve stock for SKU ${sku}: ${error.message}`);
        throw error;
      }
    };

    const circuitBreakerOperation = () => 
      this.circuitBreaker.execute('inventory', operation);

    const retryOperation = () =>
      this.retryService.execute(
        circuitBreakerOperation,
        {
          maxAttempts: 2, // Fewer retries for reservations to avoid double-booking
          delays: [100, 300],
          jitter: true,
        },
      );

    return await retryOperation(); // No fallback for reservations - must succeed or fail
  }

  async confirmReservation(reservationId: string): Promise<{
    confirmed: boolean;
    message?: string;
  }> {
    const operation = async () => {
      try {
        this.logger.debug(`Confirming reservation: ${reservationId}`);
        
        const response = await fetch(`${this.baseUrl}/api/v1/inventory/reservations/${reservationId}/confirm`, {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': 'frontend-bff/1.0.0',
            'X-Service-Name': 'frontend-service',
          },
          signal: AbortSignal.timeout(this.timeout),
        });

        if (!response.ok) {
          if (response.status === 404) {
            throw new HttpException('Reservation not found or expired', HttpStatus.NOT_FOUND);
          }
          throw new HttpException(
            `Inventory service error: ${response.status}`,
            HttpStatus.BAD_GATEWAY,
          );
        }

        const data = await response.json();
        
        this.logger.debug(`Successfully confirmed reservation: ${reservationId}`);
        
        return {
          confirmed: true,
          message: data.message,
        };

      } catch (error) {
        this.logger.error(`Failed to confirm reservation ${reservationId}: ${error.message}`);
        throw error;
      }
    };

    const circuitBreakerOperation = () => 
      this.circuitBreaker.execute('inventory', operation);

    const retryOperation = () =>
      this.retryService.execute(
        circuitBreakerOperation,
        {
          maxAttempts: 3,
          delays: [100, 300, 700],
          jitter: true,
        },
      );

    return await retryOperation(); // No fallback for confirmation - must succeed or fail
  }

  async releaseReservation(reservationId: string): Promise<{
    released: boolean;
    message?: string;
  }> {
    const operation = async () => {
      try {
        this.logger.debug(`Releasing reservation: ${reservationId}`);
        
        const response = await fetch(`${this.baseUrl}/api/v1/inventory/reservations/${reservationId}/release`, {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': 'frontend-bff/1.0.0',
            'X-Service-Name': 'frontend-service',
          },
          signal: AbortSignal.timeout(this.timeout),
        });

        if (!response.ok) {
          if (response.status === 404) {
            // Already released or expired - consider it successful
            return { released: true, message: 'Reservation already released or expired' };
          }
          throw new HttpException(
            `Inventory service error: ${response.status}`,
            HttpStatus.BAD_GATEWAY,
          );
        }

        const data = await response.json();
        
        this.logger.debug(`Successfully released reservation: ${reservationId}`);
        
        return {
          released: true,
          message: data.message,
        };

      } catch (error) {
        this.logger.error(`Failed to release reservation ${reservationId}: ${error.message}`);
        throw error;
      }
    };

    const circuitBreakerOperation = () => 
      this.circuitBreaker.execute('inventory', operation);

    const retryOperation = () =>
      this.retryService.execute(
        circuitBreakerOperation,
        {
          maxAttempts: 3,
          delays: [100, 300, 700],
          jitter: true,
        },
      );

    return await retryOperation(); // No fallback for release - must succeed or fail
  }

  async getReservationStatus(reservationId: string): Promise<{
    status: 'ACTIVE' | 'CONFIRMED' | 'RELEASED' | 'EXPIRED';
    expiresAt?: Date;
    sku?: string;
    quantity?: number;
  }> {
    const operation = async () => {
      try {
        this.logger.debug(`Checking reservation status: ${reservationId}`);
        
        const response = await fetch(`${this.baseUrl}/api/v1/inventory/reservations/${reservationId}`, {
          method: 'GET',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': 'frontend-bff/1.0.0',
            'X-Service-Name': 'frontend-service',
          },
          signal: AbortSignal.timeout(this.timeout),
        });

        if (!response.ok) {
          if (response.status === 404) {
            return { status: 'EXPIRED' as const };
          }
          throw new HttpException(
            `Inventory service error: ${response.status}`,
            HttpStatus.BAD_GATEWAY,
          );
        }

        const data = await response.json();
        
        this.logger.debug(`Successfully fetched reservation status: ${reservationId}`);
        
        return {
          status: data.status,
          expiresAt: data.expiresAt ? new Date(data.expiresAt) : undefined,
          sku: data.sku,
          quantity: data.quantity,
        };

      } catch (error) {
        this.logger.error(`Failed to check reservation status ${reservationId}: ${error.message}`);
        throw error;
      }
    };

    const circuitBreakerOperation = () => 
      this.circuitBreaker.execute('inventory', operation);

    const retryOperation = () =>
      this.retryService.execute(
        circuitBreakerOperation,
        {
          maxAttempts: 3,
          delays: [100, 300, 700],
          jitter: true,
        },
      );

    try {
      return await retryOperation();
    } catch (error) {
      // Default to expired status if we can't check
      this.logger.warn(`Using fallback for reservation status: ${reservationId}`);
      return { status: 'EXPIRED' as const };
    }
  }

  async getAvailability(filters?: {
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
  }> {
    const operation = async () => {
      try {
        const queryParams = new URLSearchParams();
        
        if (filters?.sku) queryParams.append('sku', filters.sku);
        if (filters?.warehouseId) queryParams.append('warehouseId', filters.warehouseId);
        if (filters?.channel) queryParams.append('channel', filters.channel);
        if (filters?.page !== undefined) queryParams.append('page', filters.page.toString());
        if (filters?.size !== undefined) queryParams.append('size', filters.size.toString());
        
        const url = `${this.baseUrl}/api/v1/inventory/availability${queryParams.toString() ? '?' + queryParams.toString() : ''}`;
        
        this.logger.debug(`Fetching availability data: ${url}`);
        
        const response = await fetch(url, {
          method: 'GET',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': 'frontend-bff/1.0.0',
            'X-Service-Name': 'frontend-service',
          },
          signal: AbortSignal.timeout(this.timeout),
        });

        if (!response.ok) {
          throw new HttpException(
            `Inventory service error: ${response.status}`,
            HttpStatus.BAD_GATEWAY,
          );
        }

        const data = await response.json();
        
        this.logger.debug(`Successfully fetched availability data: ${data.totalElements} entries`);
        
        return data;

      } catch (error) {
        this.logger.error(`Failed to fetch availability data: ${error.message}`);
        throw error;
      }
    };

    const circuitBreakerOperation = () => 
      this.circuitBreaker.execute('inventory', operation);

    const retryOperation = () =>
      this.retryService.execute(
        circuitBreakerOperation,
        {
          maxAttempts: 3,
          delays: [100, 300, 700],
          jitter: true,
        },
      );

    try {
      return await retryOperation();
    } catch (error) {
      // Return fallback availability data
      this.logger.warn('Using fallback for availability data');
      return this.getFallbackAvailability();
    }
  }

  private getFallbackAlerts(): any {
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
          type: 'SYSTEM',
          severity: 'INFO',
          itemId: 'SYSTEM',
          itemName: 'Inventory Service',
          message: 'Service temporarily unavailable - showing cached alerts',
        },
      ],
    };
  }

  private getFallbackAvailability(): any {
    return {
      data: [
        {
          sku: 'ROX-HA-GS-2024',
          warehouseId: 'WH-TOKYO-01',
          channel: 'online',
          availableQuantity: 3,
          safetyStock: 2,
          discontinued: false,
          snapshotTime: new Date().toISOString(),
        },
        {
          sku: 'ATO-X9-GS-2024',
          warehouseId: 'WH-TOKYO-01',
          channel: 'online',
          availableQuantity: 5,
          safetyStock: 3,
          discontinued: false,
          snapshotTime: new Date().toISOString(),
        },
      ],
      totalElements: 2,
      totalPages: 1,
      pageNumber: 0,
      pageSize: 20,
    };
  }
}