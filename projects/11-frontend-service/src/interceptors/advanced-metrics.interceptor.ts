import { Injectable, Logger, NestInterceptor, ExecutionContext, CallHandler } from '@nestjs/common';
import { Observable } from 'rxjs';
import { tap, catchError } from 'rxjs/operators';
import { Request, Response } from 'express';

/**
 * Advanced Metrics Interceptor
 * Collects comprehensive performance and business metrics
 * As specified in Section 8 of the design document
 */
@Injectable()
export class AdvancedMetricsInterceptor implements NestInterceptor {
  private readonly logger = new Logger(AdvancedMetricsInterceptor.name);
  private readonly metrics = new Map<string, any>();

  intercept(context: ExecutionContext, next: CallHandler): Observable<any> {
    const request = context.switchToHttp().getRequest<Request>();
    const response = context.switchToHttp().getResponse<Response>();
    const startTime = Date.now();
    const correlationId = request.headers['x-correlation-id'] as string;

    // Extract route and method information
    const route = this.extractRoute(request);
    const method = request.method;
    const userAgent = request.headers['user-agent'];
    const userId = this.extractUserId(request);

    return next.handle().pipe(
      tap((data) => {
        const duration = Date.now() - startTime;
        this.recordSuccessMetrics({
          route,
          method,
          duration,
          statusCode: response.statusCode,
          correlationId,
          userId,
          userAgent,
          responseSize: this.calculateResponseSize(data),
          timestamp: new Date().toISOString(),
        });
      }),
      catchError((error) => {
        const duration = Date.now() - startTime;
        this.recordErrorMetrics({
          route,
          method,
          duration,
          error: error.message,
          statusCode: error.status || 500,
          correlationId,
          userId,
          userAgent,
          timestamp: new Date().toISOString(),
        });
        throw error;
      }),
    );
  }

  private extractRoute(request: Request): string {
    // Normalize route to remove IDs and parameters for better grouping
    let route = request.route?.path || request.path;
    
    // Replace common ID patterns with placeholders
    route = route.replace(/\/\d+/g, '/:id');
    route = route.replace(/\/[a-f0-9-]{36}/g, '/:uuid');
    route = route.replace(/\/[a-f0-9]{24}/g, '/:objectId');
    
    return route;
  }

  private extractUserId(request: Request): string | undefined {
    // Extract user ID from JWT token or session
    const user = (request as any).user;
    return user?.sub || user?.userId;
  }

  private calculateResponseSize(data: any): number {
    if (!data) return 0;
    try {
      return JSON.stringify(data).length;
    } catch {
      return 0;
    }
  }

  private recordSuccessMetrics(metrics: {
    route: string;
    method: string;
    duration: number;
    statusCode: number;
    correlationId: string;
    userId?: string;
    userAgent?: string;
    responseSize: number;
    timestamp: string;
  }) {
    // Log structured metrics for Elasticsearch/Prometheus ingestion
    this.logger.log('Request completed successfully', {
      level: 'metric',
      type: 'http_request_success',
      metric_name: 'http_request_duration_ms',
      metric_value: metrics.duration,
      metric_labels: {
        route: metrics.route,
        method: metrics.method,
        status_code: metrics.statusCode.toString(),
      },
      ...metrics,
      user_id_hash: metrics.userId ? this.hashUserId(metrics.userId) : undefined,
      user_agent: this.sanitizeUserAgent(metrics.userAgent),
    });

    // Update in-memory metrics for health checks
    this.updateInMemoryMetrics(metrics);

    // Record business-specific metrics
    this.recordBusinessMetrics(metrics);
  }

  private recordErrorMetrics(metrics: {
    route: string;
    method: string;
    duration: number;
    error: string;
    statusCode: number;
    correlationId: string;
    userId?: string;
    userAgent?: string;
    timestamp: string;
  }) {
    this.logger.error('Request failed', {
      level: 'metric',
      type: 'http_request_error',
      metric_name: 'http_request_errors_total',
      metric_value: 1,
      metric_labels: {
        route: metrics.route,
        method: metrics.method,
        status_code: metrics.statusCode.toString(),
        error_type: this.categorizeError(metrics.statusCode),
      },
      ...metrics,
      user_id_hash: metrics.userId ? this.hashUserId(metrics.userId) : undefined,
      user_agent: this.sanitizeUserAgent(metrics.userAgent),
      error_message: metrics.error,
    });
  }

  private updateInMemoryMetrics(metrics: any) {
    const key = `${metrics.method}:${metrics.route}`;
    const existing = this.metrics.get(key) || {
      count: 0,
      totalDuration: 0,
      errorCount: 0,
      lastRequest: null,
    };

    existing.count++;
    existing.totalDuration += metrics.duration;
    existing.lastRequest = metrics.timestamp;

    if (metrics.statusCode >= 400) {
      existing.errorCount++;
    }

    this.metrics.set(key, existing);
  }

  private recordBusinessMetrics(metrics: any) {
    // Record specific business metrics based on endpoints
    if (metrics.route.includes('/search')) {
      this.logger.log('Search metrics', {
        level: 'business_metric',
        type: 'search_performed',
        metric_name: 'search_requests_total',
        metric_value: 1,
        search_duration_ms: metrics.duration,
        user_id_hash: metrics.userId ? this.hashUserId(metrics.userId) : undefined,
        timestamp: metrics.timestamp,
      });
    }

    if (metrics.route.includes('/orders')) {
      this.logger.log('Order metrics', {
        level: 'business_metric',
        type: 'order_operation',
        metric_name: 'order_operations_total',
        metric_value: 1,
        operation_type: metrics.method === 'POST' ? 'create' : 'read',
        duration_ms: metrics.duration,
        user_id_hash: metrics.userId ? this.hashUserId(metrics.userId) : undefined,
        timestamp: metrics.timestamp,
      });
    }

    if (metrics.route.includes('/prefetch')) {
      this.logger.log('Prefetch metrics', {
        level: 'business_metric',
        type: 'prefetch_performed',
        metric_name: 'prefetch_requests_total',
        metric_value: 1,
        prefetch_duration_ms: metrics.duration,
        response_size_bytes: metrics.responseSize,
        timestamp: metrics.timestamp,
      });
    }
  }

  private categorizeError(statusCode: number): string {
    if (statusCode >= 400 && statusCode < 500) return 'client_error';
    if (statusCode >= 500) return 'server_error';
    return 'unknown_error';
  }

  private hashUserId(userId: string): string {
    // Simple hash for privacy - in production, use proper hashing
    return Buffer.from(userId).toString('base64').substring(0, 8);
  }

  private sanitizeUserAgent(userAgent?: string): string {
    if (!userAgent) return 'unknown';
    
    // Extract browser and OS info, remove detailed version info for privacy
    const sanitized = userAgent
      .replace(/\([^)]*\)/g, '') // Remove parenthetical info
      .replace(/\/[\d.]+/g, '') // Remove version numbers
      .trim();
    
    return sanitized.substring(0, 50); // Limit length
  }

  /**
   * Get current metrics for health check endpoints
   */
  getCurrentMetrics(): Record<string, any> {
    const now = Date.now();
    const metrics: Record<string, any> = {};

    this.metrics.forEach((value, key) => {
      metrics[key] = {
        totalRequests: value.count,
        errorRate: value.errorCount / value.count,
        averageResponseTime: value.totalDuration / value.count,
        lastRequestAge: value.lastRequest ? now - new Date(value.lastRequest).getTime() : null,
      };
    });

    return {
      endpoints: metrics,
      totalEndpoints: this.metrics.size,
      generatedAt: new Date().toISOString(),
    };
  }

  /**
   * Reset metrics (useful for testing)
   */
  resetMetrics(): void {
    this.metrics.clear();
  }
}