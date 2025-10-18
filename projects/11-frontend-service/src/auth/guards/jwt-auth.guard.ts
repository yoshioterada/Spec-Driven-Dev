import { Injectable, ExecutionContext, UnauthorizedException } from '@nestjs/common';
import { AuthGuard } from '@nestjs/passport';
import { Reflector } from '@nestjs/core';
import { Observable } from 'rxjs';

/**
 * JWT Authentication Guard
 * Enforces JWT validation and optional public route access
 * As specified in Section 12.1 of the design document
 */
@Injectable()
export class JwtAuthGuard extends AuthGuard('jwt') {
  constructor(private reflector: Reflector) {
    super();
  }

  canActivate(context: ExecutionContext): boolean | Promise<boolean> | Observable<boolean> {
    // Check if route is marked as public
    const isPublic = this.reflector.getAllAndOverride<boolean>('isPublic', [
      context.getHandler(),
      context.getClass(),
    ]);

    if (isPublic) {
      return true;
    }

    // For development mode without Azure config, allow requests
    const isDevelopment = process.env.NODE_ENV === 'development';
    const hasAzureConfig = process.env.AZURE_TENANT_ID && process.env.AZURE_CLIENT_ID;

    if (isDevelopment && !hasAzureConfig) {
      const request = context.switchToHttp().getRequest();
      // Mock user for development
      request.user = {
        userId: 'dev-user-001',
        email: 'dev@example.com',
        roles: ['customer'],
        scopes: ['customer.api'],
      };
      return true;
    }

    return super.canActivate(context);
  }

  handleRequest(err: any, user: any, info: any, context: ExecutionContext) {
    // Log authentication attempts
    const request = context.switchToHttp().getRequest();
    const traceId = request.headers['x-trace-id'] || request.id;

    if (err || !user) {
      console.error(
        JSON.stringify({
          ts: new Date().toISOString(),
          level: 'WARN',
          service: 'frontend-bff',
          traceId,
          msg: 'Authentication failed',
          error: err?.message || info?.message || 'Unknown error',
        }),
      );
      throw err || new UnauthorizedException('Invalid or missing authentication token');
    }

    return user;
  }
}
