import { Injectable, Logger } from '@nestjs/common';

interface RetryConfig {
  maxAttempts: number;
  delays: number[]; // Delay in ms for each attempt
  jitter: boolean;
  retryableErrors?: (error: any) => boolean;
}

/**
 * Retry Service
 * Implements retry with exponential backoff and jitter
 * As specified in Section 10 of the design document
 */
@Injectable()
export class RetryService {
  private readonly logger = new Logger(RetryService.name);

  /**
   * Execute function with retry logic
   */
  async execute<T>(
    fn: () => Promise<T>,
    config?: Partial<RetryConfig>,
  ): Promise<T> {
    const finalConfig: RetryConfig = {
      maxAttempts: config?.maxAttempts ?? 3,
      delays: config?.delays ?? [100, 300, 700], // As per spec
      jitter: config?.jitter ?? true,
      retryableErrors: config?.retryableErrors ?? this.defaultRetryableErrors,
    };

    let lastError: any;
    for (let attempt = 0; attempt < finalConfig.maxAttempts; attempt++) {
      try {
        return await fn();
      } catch (error) {
        lastError = error;

        // Check if error is retryable
        if (finalConfig.retryableErrors && !finalConfig.retryableErrors(error)) {
          this.logger.warn(`Non-retryable error encountered: ${error.message}`);
          throw error;
        }

        // Don't delay after last attempt
        if (attempt < finalConfig.maxAttempts - 1) {
          const baseDelay = finalConfig.delays[attempt] || finalConfig.delays[finalConfig.delays.length - 1];
          const delay = finalConfig.jitter ? this.addJitter(baseDelay) : baseDelay;

          this.logger.warn(
            `Attempt ${attempt + 1}/${finalConfig.maxAttempts} failed, retrying in ${delay}ms: ${error.message}`,
          );

          await this.sleep(delay);
        }
      }
    }

    this.logger.error(`All ${finalConfig.maxAttempts} attempts failed`);
    throw lastError;
  }

  /**
   * Add jitter to delay to prevent thundering herd
   */
  private addJitter(delay: number): number {
    const jitter = Math.random() * delay * 0.1; // 10% jitter
    return Math.floor(delay + jitter);
  }

  /**
   * Default retryable error check
   * Retry on network errors, 429, 5xx errors
   */
  private defaultRetryableErrors(error: any): boolean {
    // Network errors
    if (error.code === 'ECONNREFUSED' || error.code === 'ETIMEDOUT') {
      return true;
    }

    // HTTP status codes
    const status = error.status || error.response?.status;
    if (status) {
      // Retry on 429 (Too Many Requests) and 5xx (Server Errors)
      return status === 429 || (status >= 500 && status < 600);
    }

    return false;
  }

  private sleep(ms: number): Promise<void> {
    return new Promise((resolve) => setTimeout(resolve, ms));
  }
}
