import { SetMetadata } from '@nestjs/common';

/**
 * Decorator to specify required roles for an endpoint
 * Usage: @Roles('customer', 'staff', 'admin', 'support')
 */
export const Roles = (...roles: string[]) => SetMetadata('roles', roles);
