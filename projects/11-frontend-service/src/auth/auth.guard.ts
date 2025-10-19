import {
  Injectable,
  CanActivate,
  ExecutionContext,
  UnauthorizedException,
  Logger,
} from '@nestjs/common';
import { Request } from 'express';

/**
 * Authentication Guard
 * Validates JWT tokens and extracts user information
 * As specified in Section 5.1 of the design document
 */
@Injectable()
export class AuthGuard implements CanActivate {
  private readonly logger = new Logger(AuthGuard.name);

  async canActivate(context: ExecutionContext): Promise<boolean> {
    const request = context.switchToHttp().getRequest<Request>();
    const token = this.extractTokenFromHeader(request);

    if (!token) {
      throw new UnauthorizedException('Access token is required');
    }

    try {
      // In a real implementation, this would validate the JWT token
      // For now, we'll extract user info from a mock token structure
      const payload = this.validateToken(token);
      
      // Attach user information to request
      request['user'] = payload;
      
      return true;
    } catch (error) {
      this.logger.error(`Token validation failed: ${error.message}`);
      throw new UnauthorizedException('Invalid access token');
    }
  }

  private extractTokenFromHeader(request: Request): string | undefined {
    const [type, token] = request.headers.authorization?.split(' ') ?? [];
    return type === 'Bearer' ? token : undefined;
  }

  private validateToken(token: string): any {
    // Mock token validation - in a real implementation, this would:
    // 1. Verify JWT signature with public key
    // 2. Check token expiration
    // 3. Validate issuer and audience
    // 4. Extract user claims
    
    try {
      // For development, create a mock payload from token
      const mockUserId = token.includes('user1') ? 'user1' : 
                        token.includes('user2') ? 'user2' : 
                        'mock-user-' + Math.random().toString(36).substr(2, 9);

      return {
        sub: mockUserId,
        email: `${mockUserId}@example.com`,
        name: `User ${mockUserId}`,
        roles: ['customer'],
        scopes: ['read:profile', 'read:orders', 'write:preferences'],
        iat: Math.floor(Date.now() / 1000) - 300, // 5 minutes ago
        exp: Math.floor(Date.now() / 1000) + 3600, // 1 hour from now
      };
    } catch (error) {
      throw new Error('Token validation failed');
    }
  }
}