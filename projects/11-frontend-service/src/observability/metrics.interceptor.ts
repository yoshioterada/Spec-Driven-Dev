import {
  Injectable,
  NestInterceptor,
  ExecutionContext,
  CallHandler,
} from '@nestjs/common';
import { Observable } from 'rxjs';
import { tap } from 'rxjs/operators';
import { MetricsService } from './metrics.service';

/**
 * Metrics Interceptor
 * Automatically records HTTP request metrics
 */
@Injectable()
export class MetricsInterceptor implements NestInterceptor {
  constructor(private readonly metricsService: MetricsService) {}

  intercept(context: ExecutionContext, next: CallHandler): Observable<any> {
    const request = context.switchToHttp().getRequest();
    const { method, url } = request;
    const startTime = Date.now();

    return next.handle().pipe(
      tap({
        next: () => {
          const response = context.switchToHttp().getResponse();
          const statusCode = response.statusCode;
          const duration = Date.now() - startTime;

          // Normalize URL to route pattern
          const route = this.normalizeRoute(url);
          this.metricsService.recordHttpRequest(method, route, statusCode, duration);
        },
        error: (error) => {
          const statusCode = error.status || 500;
          const duration = Date.now() - startTime;
          const route = this.normalizeRoute(url);

          this.metricsService.recordHttpRequest(method, route, statusCode, duration);
        },
      }),
    );
  }

  private normalizeRoute(url: string): string {
    // Remove query parameters
    const path = url.split('?')[0];

    // Normalize common patterns
    return path
      .replace(/\/\d+/g, '/:id') // Replace numeric IDs
      .replace(/\/[a-f0-9-]{36}/gi, '/:uuid') // Replace UUIDs
      .replace(/\/[a-z0-9]{24}/gi, '/:objectid'); // Replace MongoDB ObjectIDs
  }
}
