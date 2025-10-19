import { Injectable, CanActivate, ExecutionContext, HttpException, HttpStatus, Logger, Inject } from '@nestjs/common';
import { Request } from 'express';
import { Redis } from 'ioredis';

interface RateLimitConfig {
  windowMs: number;  // Time window in milliseconds
  maxRequests: number;  // Maximum requests per window
  keyPrefix: string;  // Redis key prefix
  skipSuccessfulRequests?: boolean;
  skipFailedRequests?: boolean;
  message?: string;
}

/**
 * Advanced Rate Limiter Guard
 * Implements sophisticated rate limiting with Redis backend
 * Supports multiple rate limiting strategies and dynamic limits
 */
@Injectable()
export class AdvancedRateLimiterGuard implements CanActivate {
  private readonly logger = new Logger(AdvancedRateLimiterGuard.name);

  constructor(
    @Inject('REDIS_CLIENT') private readonly redis: Redis,
  ) {}

  async canActivate(context: ExecutionContext): Promise<boolean> {
    const request = context.switchToHttp().getRequest<Request>();
    const response = context.switchToHttp().getResponse();

    // Determine rate limit configuration based on endpoint and user
    const config = await this.getRateLimitConfig(request);
    if (!config) {
      return true; // No rate limiting for this endpoint
    }

    // Generate rate limit key
    const key = this.generateRateLimitKey(request, config);

    try {
      // Check current rate limit status
      const rateLimitResult = await this.checkRateLimit(key, config);

      // Set rate limit headers
      this.setRateLimitHeaders(response, rateLimitResult, config);

      if (rateLimitResult.isLimited) {
        // Log rate limit violation
        this.logRateLimitViolation(request, key, rateLimitResult);

        throw new HttpException(
          {
            error: 'Rate Limit Exceeded',
            message: config.message || 'Too many requests. Please try again later.',
            retryAfter: rateLimitResult.resetTime,
            limit: config.maxRequests,
            remaining: 0,
            resetTime: rateLimitResult.resetTime,
          },
          HttpStatus.TOO_MANY_REQUESTS,
        );
      }

      return true;
    } catch (error) {
      if (error instanceof HttpException) {
        throw error;
      }

      // Redis error - allow request but log the issue
      this.logger.error('Rate limiter Redis error', {
        error: error.message,
        key,
        correlationId: request.headers['x-correlation-id'],
      });

      return true; // Fail open for availability
    }
  }

  private async getRateLimitConfig(request: Request): Promise<RateLimitConfig | null> {
    const path = request.path;
    const method = request.method;
    const user = (request as any).user;

    // Define rate limit configurations for different endpoints
    const configs: Record<string, RateLimitConfig> = {
      // Search endpoints - more restrictive for anonymous users
      'GET:/api/v1/search': {
        windowMs: 60 * 1000, // 1 minute
        maxRequests: user ? 60 : 20, // 60 for authenticated, 20 for anonymous
        keyPrefix: 'rate_limit:search',
        message: 'Search rate limit exceeded. Please wait before searching again.',
      },

      // Prefetch endpoints - moderate limits
      'GET:/api/v1/prefetch': {
        windowMs: 60 * 1000,
        maxRequests: 30,
        keyPrefix: 'rate_limit:prefetch',
      },

      // Order endpoints - strict limits for POST operations
      'POST:/api/v1/orders': {
        windowMs: 60 * 1000,
        maxRequests: user?.role === 'premium' ? 10 : 5,
        keyPrefix: 'rate_limit:orders:create',
        message: 'Order creation rate limit exceeded.',
      },

      'GET:/api/v1/orders': {
        windowMs: 60 * 1000,
        maxRequests: 30,
        keyPrefix: 'rate_limit:orders:read',
      },

      // Payment endpoints - very strict
      'POST:/api/v1/payments': {
        windowMs: 60 * 1000,
        maxRequests: 3,
        keyPrefix: 'rate_limit:payments',
        message: 'Payment rate limit exceeded for security.',
      },

      // Authentication endpoints
      'POST:/api/v1/auth': {
        windowMs: 15 * 60 * 1000, // 15 minutes
        maxRequests: 5,
        keyPrefix: 'rate_limit:auth',
        message: 'Authentication rate limit exceeded.',
      },

      // Customer home - generous limits
      'GET:/api/v1/customers/home': {
        windowMs: 60 * 1000,
        maxRequests: 100,
        keyPrefix: 'rate_limit:customer:home',
      },

      // Default for other endpoints
      'DEFAULT': {
        windowMs: 60 * 1000,
        maxRequests: 60,
        keyPrefix: 'rate_limit:default',
      },
    };

    const configKey = `${method}:${path}`;
    return configs[configKey] || configs['DEFAULT'];
  }

  private generateRateLimitKey(request: Request, config: RateLimitConfig): string {
    const user = (request as any).user;
    let identifier: string;

    if (user?.sub) {
      // Authenticated user - use user ID
      identifier = `user:${user.sub}`;
    } else {
      // Anonymous user - use IP address
      const ip = this.getClientIp(request);
      identifier = `ip:${ip}`;
    }

    const windowStart = Math.floor(Date.now() / config.windowMs) * config.windowMs;
    return `${config.keyPrefix}:${identifier}:${windowStart}`;
  }

  private async checkRateLimit(key: string, config: RateLimitConfig): Promise<{
    count: number;
    isLimited: boolean;
    resetTime: number;
    remaining: number;
  }> {
    const pipeline = this.redis.pipeline();
    
    // Increment counter
    pipeline.incr(key);
    pipeline.expire(key, Math.ceil(config.windowMs / 1000));
    
    const results = await pipeline.exec();
    const count = results?.[0]?.[1] as number || 0;

    const windowStart = Math.floor(Date.now() / config.windowMs) * config.windowMs;
    const resetTime = windowStart + config.windowMs;
    const remaining = Math.max(0, config.maxRequests - count);
    const isLimited = count > config.maxRequests;

    return {
      count,
      isLimited,
      resetTime,
      remaining,
    };
  }

  private setRateLimitHeaders(response: any, result: any, config: RateLimitConfig): void {
    try {
      // Fastify compatibility - use header() method instead of setHeader()
      if (typeof response.header === 'function') {
        response.header('X-RateLimit-Limit', config.maxRequests);
        response.header('X-RateLimit-Remaining', result.remaining);
        response.header('X-RateLimit-Reset', Math.ceil(result.resetTime / 1000));
        response.header('X-RateLimit-Window', config.windowMs);

        if (result.isLimited) {
          response.header('Retry-After', Math.ceil((result.resetTime - Date.now()) / 1000));
        }
      } else if (typeof response.setHeader === 'function') {
        // Express compatibility
        response.setHeader('X-RateLimit-Limit', config.maxRequests);
        response.setHeader('X-RateLimit-Remaining', result.remaining);
        response.setHeader('X-RateLimit-Reset', Math.ceil(result.resetTime / 1000));
        response.setHeader('X-RateLimit-Window', config.windowMs);

        if (result.isLimited) {
          response.setHeader('Retry-After', Math.ceil((result.resetTime - Date.now()) / 1000));
        }
      }
    } catch (error) {
      // Silently fail header setting to avoid breaking the request
      this.logger.debug('Failed to set rate limit headers', { error: error.message });
    }
  }

  private logRateLimitViolation(request: Request, key: string, result: any): void {
    const user = (request as any).user;
    const correlationId = request.headers['x-correlation-id'];

    this.logger.warn('Rate limit exceeded', {
      level: 'security',
      type: 'rate_limit_violation',
      key,
      count: result.count,
      user_id_hash: user?.sub ? this.hashUserId(user.sub) : undefined,
      ip: this.getClientIp(request),
      user_agent: request.headers['user-agent'],
      path: request.path,
      method: request.method,
      correlation_id: correlationId,
      timestamp: new Date().toISOString(),
      reset_time: new Date(result.resetTime).toISOString(),
    });
  }

  private getClientIp(request: Request): string {
    // Get real IP considering proxies and load balancers
    const forwarded = request.headers['x-forwarded-for'] as string;
    const realIp = request.headers['x-real-ip'] as string;
    const clientIp = request.connection?.remoteAddress;

    if (forwarded) {
      // X-Forwarded-For can contain multiple IPs, take the first one
      return forwarded.split(',')[0].trim();
    }

    if (realIp) {
      return realIp;
    }

    return clientIp || 'unknown';
  }

  private hashUserId(userId: string): string {
    // Simple hash for privacy - in production, use proper hashing
    return Buffer.from(userId).toString('base64').substring(0, 8);
  }

  /**
   * Get current rate limit status for monitoring
   */
  async getRateLimitStatus(keyPattern: string): Promise<any[]> {
    try {
      const keys = await this.redis.keys(`${keyPattern}*`);
      const pipeline = this.redis.pipeline();

      keys.forEach(key => {
        pipeline.get(key);
        pipeline.ttl(key);
      });

      const results = await pipeline.exec();
      const status = [];

      for (let i = 0; i < keys.length; i++) {
        const key = keys[i];
        const count = results?.[i * 2]?.[1] as number || 0;
        const ttl = results?.[i * 2 + 1]?.[1] as number || 0;

        status.push({
          key,
          count,
          ttl,
          expiresAt: ttl > 0 ? new Date(Date.now() + ttl * 1000).toISOString() : null,
        });
      }

      return status;
    } catch (error) {
      this.logger.error('Failed to get rate limit status', { error: error.message });
      return [];
    }
  }

  /**
   * Clear rate limits for testing or admin operations
   */
  async clearRateLimits(keyPattern?: string): Promise<number> {
    try {
      const pattern = keyPattern || 'rate_limit:*';
      const keys = await this.redis.keys(pattern);
      
      if (keys.length === 0) {
        return 0;
      }

      const deletedCount = await this.redis.del(...keys);
      this.logger.log(`Cleared ${deletedCount} rate limit keys`, { pattern });
      
      return deletedCount;
    } catch (error) {
      this.logger.error('Failed to clear rate limits', { error: error.message });
      return 0;
    }
  }
}