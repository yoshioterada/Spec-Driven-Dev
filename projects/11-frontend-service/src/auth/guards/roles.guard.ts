import { Injectable, CanActivate, ExecutionContext, ForbiddenException } from '@nestjs/common';
import { Reflector } from '@nestjs/core';

/**
 * Roles Guard for RBAC enforcement
 * Validates user roles against required roles for the endpoint
 * As specified in Section 12.1 of the design document
 */
@Injectable()
export class RolesGuard implements CanActivate {
  constructor(private reflector: Reflector) {}

  canActivate(context: ExecutionContext): boolean {
    const requiredRoles = this.reflector.getAllAndOverride<string[]>('roles', [
      context.getHandler(),
      context.getClass(),
    ]);

    if (!requiredRoles || requiredRoles.length === 0) {
      // No specific roles required
      return true;
    }

    const request = context.switchToHttp().getRequest();
    const user = request.user;

    if (!user || !user.roles) {
      throw new ForbiddenException('User roles not found');
    }

    const hasRole = requiredRoles.some((role) => user.roles.includes(role));

    if (!hasRole) {
      const traceId = request.headers['x-trace-id'] || request.id;
      console.warn(
        JSON.stringify({
          ts: new Date().toISOString(),
          level: 'WARN',
          service: 'frontend-bff',
          traceId,
          userId: user.userId,
          msg: 'Access denied: insufficient roles',
          required: requiredRoles,
          actual: user.roles,
        }),
      );
      throw new ForbiddenException(`Required roles: ${requiredRoles.join(', ')}`);
    }

    return true;
  }
}
