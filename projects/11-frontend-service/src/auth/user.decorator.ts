import { createParamDecorator, ExecutionContext } from '@nestjs/common';

/**
 * User Parameter Decorator
 * Extracts user information from authenticated request
 * As specified in Section 5.1 of the design document
 */
export const User = createParamDecorator(
  (data: string | undefined, ctx: ExecutionContext) => {
    const request = ctx.switchToHttp().getRequest();
    const user = request.user;

    if (!user) {
      return null;
    }

    // If a specific field is requested, return that field
    if (data) {
      return user[data];
    }

    // Otherwise return the full user object
    return user;
  },
);

/**
 * User ID Parameter Decorator
 * Convenience decorator to extract just the user ID
 */
export const UserId = createParamDecorator(
  (data: unknown, ctx: ExecutionContext) => {
    const request = ctx.switchToHttp().getRequest();
    return request.user?.sub;
  },
);

/**
 * User Roles Parameter Decorator
 * Convenience decorator to extract user roles
 */
export const UserRoles = createParamDecorator(
  (data: unknown, ctx: ExecutionContext) => {
    const request = ctx.switchToHttp().getRequest();
    return request.user?.roles || [];
  },
);

/**
 * User Scopes Parameter Decorator
 * Convenience decorator to extract user scopes
 */
export const UserScopes = createParamDecorator(
  (data: unknown, ctx: ExecutionContext) => {
    const request = ctx.switchToHttp().getRequest();
    return request.user?.scopes || [];
  },
);