import { Injectable, Logger, HttpException, HttpStatus } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { IUserClient } from './downstream-client.interface';
import { CircuitBreakerService } from '../resilience/circuit-breaker.service';
import { RetryService } from '../resilience/retry.service';
import { FallbackService } from '../resilience/fallback.service';

@Injectable()
export class UserManagementClient implements IUserClient {
  private readonly logger = new Logger(UserManagementClient.name);
  private readonly baseUrl: string;
  private readonly timeout: number;

  constructor(
    private readonly configService: ConfigService,
    private readonly circuitBreaker: CircuitBreakerService,
    private readonly retryService: RetryService,
    private readonly fallbackService: FallbackService,
  ) {
    this.baseUrl = this.configService.get<string>('USER_MANAGEMENT_SERVICE_URL', 'http://user-management:8080');
    this.timeout = this.configService.get<number>('USER_MANAGEMENT_TIMEOUT_MS', 3000);
  }

  async getProfile(userId: string): Promise<{
    userId: string;
    name: string;
    email: string;
    roles: string[];
    preferences: Record<string, any>;
  }> {
    const operation = async () => {
      try {
        this.logger.debug(`Fetching profile for user: ${userId}`);
        
        const response = await fetch(`${this.baseUrl}/api/v1/users/${userId}/profile`, {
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
            throw new HttpException('User not found', HttpStatus.NOT_FOUND);
          }
          if (response.status === 401) {
            throw new HttpException('Unauthorized', HttpStatus.UNAUTHORIZED);
          }
          throw new HttpException(
            `User Management service error: ${response.status}`,
            HttpStatus.BAD_GATEWAY,
          );
        }

        const data = await response.json();
        
        this.logger.debug(`Successfully fetched profile for user: ${userId}`);
        
        return {
          userId: data.userId,
          name: data.name,
          email: data.email,
          roles: data.roles || ['customer'],
          preferences: data.preferences || {},
        };

      } catch (error) {
        this.logger.error(`Failed to fetch profile for user ${userId}: ${error.message}`);
        throw error;
      }
    };

    // Apply circuit breaker pattern
    const circuitBreakerOperation = () => 
      this.circuitBreaker.execute('user-management', operation);

    // Apply retry pattern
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
      // Apply fallback pattern
      this.logger.warn(`Using fallback for user profile: ${userId}`);
      return this.fallbackService.getUserProfileFallback(userId);
    }
  }

  async updatePreferences(userId: string, preferences: Record<string, any>): Promise<void> {
    const operation = async () => {
      try {
        this.logger.debug(`Updating preferences for user: ${userId}`);
        
        const response = await fetch(`${this.baseUrl}/api/v1/users/${userId}/preferences`, {
          method: 'PUT',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': 'frontend-bff/1.0.0',
            'X-Service-Name': 'frontend-service',
          },
          body: JSON.stringify({ preferences }),
          signal: AbortSignal.timeout(this.timeout),
        });

        if (!response.ok) {
          if (response.status === 404) {
            throw new HttpException('User not found', HttpStatus.NOT_FOUND);
          }
          if (response.status === 401) {
            throw new HttpException('Unauthorized', HttpStatus.UNAUTHORIZED);
          }
          throw new HttpException(
            `User Management service error: ${response.status}`,
            HttpStatus.BAD_GATEWAY,
          );
        }

        this.logger.debug(`Successfully updated preferences for user: ${userId}`);

      } catch (error) {
        this.logger.error(`Failed to update preferences for user ${userId}: ${error.message}`);
        throw error;
      }
    };

    // Apply circuit breaker and retry patterns
    const circuitBreakerOperation = () => 
      this.circuitBreaker.execute('user-management', operation);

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
      await retryOperation();
    } catch (error) {
      // For write operations, we don't use fallback - we need to fail fast
      this.logger.error(`Failed to update user preferences after retries: ${userId}`);
      throw error;
    }
  }

  async validateJwtToken(token: string): Promise<{
    valid: boolean;
    userId?: string;
    roles?: string[];
    scopes?: string[];
    expiresAt?: Date;
  }> {
    const operation = async () => {
      try {
        this.logger.debug('Validating JWT token');
        
        const response = await fetch(`${this.baseUrl}/api/v1/auth/validate`, {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'Authorization': `Bearer ${token}`,
            'User-Agent': 'frontend-bff/1.0.0',
            'X-Service-Name': 'frontend-service',
          },
          body: JSON.stringify({ token }),
          signal: AbortSignal.timeout(this.timeout),
        });

        if (!response.ok) {
          if (response.status === 401) {
            return { valid: false };
          }
          throw new HttpException(
            `User Management service error: ${response.status}`,
            HttpStatus.BAD_GATEWAY,
          );
        }

        const data = await response.json();
        
        return {
          valid: true,
          userId: data.userId,
          roles: data.roles || [],
          scopes: data.scopes || [],
          expiresAt: data.expiresAt ? new Date(data.expiresAt) : undefined,
        };

      } catch (error) {
        this.logger.error(`Failed to validate JWT token: ${error.message}`);
        throw error;
      }
    };

    // Apply circuit breaker pattern
    const circuitBreakerOperation = () => 
      this.circuitBreaker.execute('user-management', operation);

    // Apply retry pattern
    const retryOperation = () =>
      this.retryService.execute(
        circuitBreakerOperation,
        {
          maxAttempts: 2, // Fewer retries for auth operations
          delays: [50, 150],
          jitter: true,
        },
      );

    try {
      return await retryOperation();
    } catch (error) {
      // For auth validation, we fail fast - no fallback
      this.logger.error('JWT validation failed after retries');
      return { valid: false };
    }
  }
}