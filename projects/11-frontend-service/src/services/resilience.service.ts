import { Injectable, Inject, Logger } from '@nestjs/common';
import { CircuitBreakerService } from '../resilience/circuit-breaker.service';
import { RetryService } from '../resilience/retry.service';
import { FallbackService } from '../resilience/fallback.service';

export interface IResilienceService {
  executeWithResilience<T>(
    operation: () => Promise<T>,
    options: {
      serviceName: string;
      operationName: string;
      timeout?: number;
      retries?: number;
      fallback?: () => T | Promise<T>;
    }
  ): Promise<T>;
}

/**
 * Resilience Service
 * Provides comprehensive resilience patterns including circuit breaker, retry, and fallback
 */
@Injectable()
export class ResilienceService implements IResilienceService {
  private readonly logger = new Logger(ResilienceService.name);

  constructor(
    private readonly circuitBreakerService: CircuitBreakerService,
    private readonly retryService: RetryService,
    private readonly fallbackService: FallbackService,
  ) {}

  async executeWithResilience<T>(
    operation: () => Promise<T>,
    options: {
      serviceName: string;
      operationName: string;
      timeout?: number;
      retries?: number;
      fallback?: () => T | Promise<T>;
    }
  ): Promise<T> {
    const { serviceName, operationName, timeout = 5000, retries = 3, fallback } = options;
    const circuitKey = `${serviceName}:${operationName}`;

    try {
      // Execute with circuit breaker
      const result = await this.circuitBreakerService.execute(
        circuitKey,
        async () => {
          // Execute with retry
          return await this.retryService.execute(
            async () => {
              // Execute with timeout
              const timeoutPromise = new Promise<never>((_, reject) => {
                setTimeout(() => reject(new Error('Operation timeout')), timeout);
              });

              return Promise.race([operation(), timeoutPromise]);
            },
            { maxAttempts: retries }
          );
        },
        {
          failureThreshold: 5,
          successThreshold: 3,
          timeout: 60000,
          windowSize: 10,
        }
      );

      return result;
    } catch (error) {
      this.logger.error(`Operation failed for ${circuitKey}`, {
        error: error.message,
        serviceName,
        operationName,
      });

      // Execute fallback if available
      if (fallback) {
        this.logger.warn(`Executing fallback for ${circuitKey}`);
        try {
          return await Promise.resolve(fallback());
        } catch (fallbackError) {
          this.logger.error(`Fallback also failed for ${circuitKey}`, {
            error: fallbackError.message,
          });
          throw error; // Throw original error
        }
      }

      throw error;
    }
  }
}