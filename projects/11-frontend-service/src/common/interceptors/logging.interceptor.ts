import {
  Injectable,
  NestInterceptor,
  ExecutionContext,
  CallHandler,
  Logger,
} from '@nestjs/common';
import { Observable } from 'rxjs';
import { tap } from 'rxjs/operators';

/**
 * Logging interceptor that emits structured JSON logs with PII masking
 * as specified in Section 11.2 of the design document.
 */
@Injectable()
export class LoggingInterceptor implements NestInterceptor {
  private readonly logger = new Logger('HTTP');

  intercept(context: ExecutionContext, next: CallHandler): Observable<any> {
    const request = context.switchToHttp().getRequest();
    const { method, url, headers } = request;
    const userAgent = headers['user-agent'] || '';
    const traceId = headers['x-trace-id'] || headers['traceparent'] || request.id || 'unknown';
    const startTime = Date.now();

    // Extract and hash userId if present (PII protection)
    const userId = headers['x-user-id'];
    const userIdHash = userId ? this.hashUserId(userId) : undefined;

    return next.handle().pipe(
      tap({
        next: () => {
          const statusCode = context.switchToHttp().getResponse().statusCode;
          const duration = Date.now() - startTime;

          // Structured JSON log
          this.logger.log(
            JSON.stringify({
              ts: new Date().toISOString(),
              level: 'INFO',
              service: 'frontend-bff',
              traceId,
              method,
              url,
              statusCode,
              duration,
              userAgent,
              userIdHash,
            }),
          );
        },
        error: (error) => {
          const duration = Date.now() - startTime;

          this.logger.error(
            JSON.stringify({
              ts: new Date().toISOString(),
              level: 'ERROR',
              service: 'frontend-bff',
              traceId,
              method,
              url,
              duration,
              error: error.message,
              userAgent,
              userIdHash,
            }),
          );
        },
      }),
    );
  }

  /**
   * Hash userId for PII protection (non-reversible)
   * In production, this should use a proper cryptographic hash with salt
   */
  private hashUserId(userId: string): string {
    // Simple hash for now - should be replaced with proper crypto hash + salt
    let hash = 0;
    for (let i = 0; i < userId.length; i++) {
      const char = userId.charCodeAt(i);
      hash = (hash << 5) - hash + char;
      hash = hash & hash;
    }
    return Math.abs(hash).toString(16).substring(0, 6);
  }
}
