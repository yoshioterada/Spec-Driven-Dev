import { Injectable, UnauthorizedException } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { PassportStrategy } from '@nestjs/passport';
import { Strategy, ExtractJwt } from 'passport-jwt';
import { passportJwtSecret } from 'jwks-rsa';

/**
 * JWT Strategy for Azure Entra ID token validation
 * Validates RS256 tokens using JWKS endpoint
 * As specified in Section 12.1 of the design document
 */
@Injectable()
export class JwtStrategy extends PassportStrategy(Strategy) {
  constructor(private configService: ConfigService) {
    const tenantId = configService.get<string>('AZURE_TENANT_ID');
    const clientId = configService.get<string>('AZURE_CLIENT_ID');

    if (!tenantId || !clientId) {
      console.warn(
        'Azure Entra ID not configured. JWT validation will be disabled in development mode.',
      );
    }

    super({
      jwtFromRequest: ExtractJwt.fromAuthHeaderAsBearerToken(),
      // Azure Entra ID JWKS endpoint
      secretOrKeyProvider: tenantId
        ? passportJwtSecret({
            cache: true,
            rateLimit: true,
            jwksRequestsPerMinute: 5,
            jwksUri: `https://login.microsoftonline.com/${tenantId}/discovery/v2.0/keys`,
          })
        : () => 'development-secret', // Fallback for development
      audience: clientId || 'frontend-bff',
      issuer: tenantId ? `https://login.microsoftonline.com/${tenantId}/v2.0` : undefined,
      algorithms: ['RS256'],
      passReqToCallback: false,
    });
  }

  async validate(payload: any) {
    // Validate required claims
    if (!payload.sub) {
      throw new UnauthorizedException('Invalid token: missing subject claim');
    }

    // Extract roles from token
    const roles = payload.roles || [];
    const scopes = payload.scope ? payload.scope.split(' ') : [];

    // Return user object that will be attached to request
    return {
      userId: payload.sub,
      email: payload.email,
      roles,
      scopes,
      deviceHash: payload.device_hash,
      aud: payload.aud,
      iss: payload.iss,
    };
  }
}
