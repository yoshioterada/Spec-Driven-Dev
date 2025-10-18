import { createParamDecorator, ExecutionContext } from '@nestjs/common';

/**
 * Decorator to get current authenticated user from request
 * Usage: @CurrentUser() user: UserPayload
 */
export const CurrentUser = createParamDecorator((data: string, ctx: ExecutionContext) => {
  const request = ctx.switchToHttp().getRequest();
  const user = request.user;

  return data ? user?.[data] : user;
});

export interface UserPayload {
  userId: string;
  email?: string;
  roles: string[];
  scopes: string[];
  deviceHash?: string;
  aud: string;
  iss: string;
}
