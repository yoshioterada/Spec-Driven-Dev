import { Injectable, NestMiddleware, Logger } from '@nestjs/common';
import { Request, Response, NextFunction } from 'express';
import { randomUUID } from 'crypto';

/**
 * Security Headers Middleware
 * Adds comprehensive security headers and correlation tracking
 * As specified in Section 8 of the design document
 */
@Injectable()
export class SecurityHeadersMiddleware implements NestMiddleware {
  private readonly logger = new Logger(SecurityHeadersMiddleware.name);

  use(req: Request, res: Response, next: NextFunction) {
    // Generate correlation ID if not present
    const correlationId = req.headers['x-correlation-id'] as string || randomUUID();
    req.headers['x-correlation-id'] = correlationId;
    
    // Set correlation ID in response header
    res.setHeader('X-Correlation-ID', correlationId);

    // Security Headers
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('X-Frame-Options', 'DENY');
    res.setHeader('X-XSS-Protection', '1; mode=block');
    res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');
    res.setHeader('Permissions-Policy', 'geolocation=(), microphone=(), camera=()');
    res.setHeader('Strict-Transport-Security', 'max-age=31536000; includeSubDomains; preload');
    
    // Content Security Policy
    res.setHeader(
      'Content-Security-Policy',
      "default-src 'self'; " +
      "script-src 'self' 'unsafe-inline' 'unsafe-eval' https://cdn.jsdelivr.net https://unpkg.com; " +
      "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; " +
      "font-src 'self' https://fonts.gstatic.com; " +
      "img-src 'self' data: https:; " +
      "connect-src 'self' https: wss:; " +
      "frame-ancestors 'none'; " +
      "base-uri 'self'; " +
      "form-action 'self'",
    );

    // Rate limiting headers (would be set by actual rate limiter)
    if (!res.getHeader('X-RateLimit-Limit')) {
      res.setHeader('X-RateLimit-Limit', '1000');
      res.setHeader('X-RateLimit-Remaining', '999');
      res.setHeader('X-RateLimit-Reset', Math.floor(Date.now() / 1000) + 3600);
    }

    // API versioning header
    res.setHeader('X-API-Version', 'v1');

    // Request start time for metrics
    (req as any).startTime = Date.now();

    // Log security-relevant request details
    this.logSecurityInfo(req, correlationId);

    next();
  }

  private logSecurityInfo(req: Request, correlationId: string) {
    const securityInfo = {
      timestamp: new Date().toISOString(),
      correlationId,
      method: req.method,
      path: req.path,
      userAgent: req.headers['user-agent'],
      ip: req.ip || req.connection.remoteAddress,
      referer: req.headers.referer,
      origin: req.headers.origin,
      contentType: req.headers['content-type'],
      authorization: req.headers.authorization ? 'Bearer [REDACTED]' : undefined,
      xForwardedFor: req.headers['x-forwarded-for'],
      xRealIp: req.headers['x-real-ip'],
    };

    // Log potential security concerns
    if (req.headers.origin && !this.isAllowedOrigin(req.headers.origin as string)) {
      this.logger.warn(`Potentially suspicious origin: ${req.headers.origin}`, {
        ...securityInfo,
        level: 'security_warning',
        type: 'suspicious_origin',
      });
    }

    // Log all requests for audit purposes (structured logging)
    this.logger.log('Security audit log', {
      ...securityInfo,
      level: 'audit',
      type: 'request_received',
    });
  }

  private isAllowedOrigin(origin: string): boolean {
    const allowedOrigins = [
      'https://localhost:3000',
      'https://localhost:3001',
      'https://ski-shop.example.com',
      'https://admin.ski-shop.example.com',
      // Add your allowed origins here
    ];
    
    return allowedOrigins.includes(origin) || origin.endsWith('.ski-shop.example.com');
  }
}