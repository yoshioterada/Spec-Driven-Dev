/**
 * Resilience Service Interface
 * Provides circuit breaker, retry, and timeout functionality
 * As specified in Section 6 of the design document
 */
export interface IResilienceService {
  /**
   * Execute operation with resilience patterns
   */
  executeWithResilience<T>(
    serviceName: string,
    operationName: string,
    operation: () => Promise<T>,
    options?: {
      fallback?: () => T | Promise<T>;
      timeout?: number;
      retryAttempts?: number;
      circuitBreakerEnabled?: boolean;
    },
  ): Promise<T>;

  /**
   * Get circuit breaker status for a service
   */
  getCircuitBreakerStatus(serviceName: string): {
    state: 'CLOSED' | 'OPEN' | 'HALF_OPEN';
    failureCount: number;
    successCount: number;
    lastFailureTime?: Date;
    nextAttemptTime?: Date;
  };

  /**
   * Reset circuit breaker for a service
   */
  resetCircuitBreaker(serviceName: string): void;

  /**
   * Get resilience metrics for monitoring
   */
  getMetrics(): {
    services: Record<string, {
      circuitBreakerState: string;
      successRate: number;
      averageResponseTime: number;
      failureCount: number;
      totalRequests: number;
    }>;
  };
}