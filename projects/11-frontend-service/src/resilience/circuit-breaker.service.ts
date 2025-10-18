import { Injectable, Logger } from '@nestjs/common';

enum CircuitState {
  CLOSED = 'CLOSED',
  OPEN = 'OPEN',
  HALF_OPEN = 'HALF_OPEN',
}

interface CircuitBreakerConfig {
  failureThreshold: number;
  successThreshold: number;
  timeout: number;
  windowSize: number;
}

/**
 * Circuit Breaker Service
 * Implements circuit breaker pattern for resilience
 * As specified in Section 10 of the design document
 */
@Injectable()
export class CircuitBreakerService {
  private readonly logger = new Logger(CircuitBreakerService.name);
  private circuits = new Map<string, CircuitBreaker>();

  /**
   * Execute function with circuit breaker protection
   */
  async execute<T>(
    key: string,
    fn: () => Promise<T>,
    config?: Partial<CircuitBreakerConfig>,
  ): Promise<T> {
    const circuit = this.getOrCreateCircuit(key, config);
    return circuit.execute(fn);
  }

  /**
   * Get circuit state for monitoring
   */
  getState(key: string): CircuitState | undefined {
    return this.circuits.get(key)?.getState();
  }

  /**
   * Reset circuit manually
   */
  reset(key: string): void {
    const circuit = this.circuits.get(key);
    if (circuit) {
      circuit.reset();
      this.logger.log(`Circuit breaker ${key} manually reset`);
    }
  }

  private getOrCreateCircuit(
    key: string,
    config?: Partial<CircuitBreakerConfig>,
  ): CircuitBreaker {
    if (!this.circuits.has(key)) {
      this.circuits.set(key, new CircuitBreaker(key, config, this.logger));
    }
    return this.circuits.get(key)!;
  }
}

/**
 * Circuit Breaker Implementation
 */
class CircuitBreaker {
  private state: CircuitState = CircuitState.CLOSED;
  private failures = 0;
  private successes = 0;
  private lastFailureTime: number = 0;
  private readonly config: CircuitBreakerConfig;

  constructor(
    private readonly key: string,
    config?: Partial<CircuitBreakerConfig>,
    private readonly logger?: Logger,
  ) {
    this.config = {
      failureThreshold: config?.failureThreshold ?? 5,
      successThreshold: config?.successThreshold ?? 2,
      timeout: config?.timeout ?? 30000, // 30 seconds
      windowSize: config?.windowSize ?? 60000, // 60 seconds
    };
  }

  async execute<T>(fn: () => Promise<T>): Promise<T> {
    if (this.state === CircuitState.OPEN) {
      if (Date.now() - this.lastFailureTime >= this.config.timeout) {
        this.logger?.log(`Circuit breaker ${this.key} entering HALF_OPEN state`);
        this.state = CircuitState.HALF_OPEN;
      } else {
        throw new Error(`Circuit breaker ${this.key} is OPEN`);
      }
    }

    try {
      const result = await fn();
      this.onSuccess();
      return result;
    } catch (error) {
      this.onFailure();
      throw error;
    }
  }

  getState(): CircuitState {
    return this.state;
  }

  reset(): void {
    this.state = CircuitState.CLOSED;
    this.failures = 0;
    this.successes = 0;
  }

  private onSuccess(): void {
    if (this.state === CircuitState.HALF_OPEN) {
      this.successes++;
      if (this.successes >= this.config.successThreshold) {
        this.logger?.log(`Circuit breaker ${this.key} closing after ${this.successes} successes`);
        this.reset();
      }
    } else {
      this.failures = 0;
    }
  }

  private onFailure(): void {
    this.failures++;
    this.lastFailureTime = Date.now();

    if (this.state === CircuitState.HALF_OPEN) {
      this.logger?.warn(`Circuit breaker ${this.key} opening after failure in HALF_OPEN state`);
      this.state = CircuitState.OPEN;
      this.successes = 0;
    } else if (this.failures >= this.config.failureThreshold) {
      this.logger?.warn(
        `Circuit breaker ${this.key} opening after ${this.failures} failures`,
      );
      this.state = CircuitState.OPEN;
    }
  }
}
