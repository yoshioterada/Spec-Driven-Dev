import { Injectable, Logger, Inject } from '@nestjs/common';
import { HttpService } from '@nestjs/axios';
import { ConfigService } from '@nestjs/config';
import { firstValueFrom } from 'rxjs';
import { IAuthenticationClient } from './downstream-client.interface';
import { RESILIENCE_SERVICE_TOKEN } from './downstream-client.tokens';
import { IResilienceService } from '../resilience/resilience.interface';

/**
 * Authentication Service Client Implementation
 * Handles session validation, token introspection, and authentication operations
 * As specified in Section 4 of the design document
 */
@Injectable()
export class AuthenticationClient implements IAuthenticationClient {
  private readonly logger = new Logger(AuthenticationClient.name);
  private readonly baseUrl: string;
  private readonly serviceName = 'authentication-service';

  constructor(
    private readonly httpService: HttpService,
    private readonly configService: ConfigService,
    @Inject(RESILIENCE_SERVICE_TOKEN)
    private readonly resilienceService: IResilienceService,
  ) {
    this.baseUrl = this.configService.get<string>('AUTH_SERVICE_URL') || 'http://localhost:8001';
  }

  /**
   * Validate user session and retrieve session information
   */
  async validateSession(userId: string): Promise<{
    valid: boolean;
    expiresAt: Date;
    roles: string[];
    scopes: string[];
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'validateSession',
      async () => {
        this.logger.log(`Validating session for user ${userId}`);

        const response = await firstValueFrom(
          this.httpService.get(`${this.baseUrl}/api/v1/sessions/${userId}/validate`, {
            timeout: 3000, // Auth validation should be fast
            headers: {
              'Accept': 'application/json',
            },
          }),
        );

        const data = response.data;
        
        return {
          valid: data.valid,
          expiresAt: new Date(data.expiresAt),
          roles: data.roles || [],
          scopes: data.scopes || [],
        };
      },
      {
        fallback: () => ({
          valid: false,
          expiresAt: new Date(),
          roles: [],
          scopes: [],
        }),
      },
    );
  }

  /**
   * Revoke user session with specified reason
   */
  async revokeSession(userId: string, reason: string): Promise<void> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'revokeSession',
      async () => {
        this.logger.log(`Revoking session for user ${userId}, reason: ${reason}`);

        await firstValueFrom(
          this.httpService.post(
            `${this.baseUrl}/api/v1/sessions/${userId}/revoke`,
            { reason },
            {
              timeout: 5000,
              headers: {
                'Content-Type': 'application/json',
              },
            },
          ),
        );

        this.logger.log(`Successfully revoked session for user ${userId}`);
      },
      {
        fallback: async () => {
          this.logger.warn(`Failed to revoke session for user ${userId} - service unavailable`);
          // In fallback, we can't actually revoke but we log the attempt
        },
      },
    );
  }

  /**
   * Introspect JWT token and get token information
   */
  async introspectToken(token: string): Promise<{
    active: boolean;
    sub?: string;
    exp?: number;
    iat?: number;
    scope?: string;
    roles?: string[];
    client_id?: string;
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'introspectToken',
      async () => {
        this.logger.log('Introspecting JWT token');

        const response = await firstValueFrom(
          this.httpService.post(
            `${this.baseUrl}/api/v1/tokens/introspect`,
            { token },
            {
              timeout: 3000,
              headers: {
                'Content-Type': 'application/json',
              },
            },
          ),
        );

        const data = response.data;
        
        return {
          active: data.active,
          sub: data.sub,
          exp: data.exp,
          iat: data.iat,
          scope: data.scope,
          roles: data.roles,
          client_id: data.client_id,
        };
      },
      {
        fallback: () => ({
          active: false,
          sub: null,
          exp: null,
          iat: null,
          scope: null,
          roles: null,
          client_id: null,
        }),
      },
    );
  }

  /**
   * Refresh access token using refresh token
   */
  async refreshToken(refreshToken: string): Promise<{
    access_token: string;
    refresh_token: string;
    expires_in: number;
    token_type: string;
    scope?: string;
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'refreshToken',
      async () => {
        this.logger.log('Refreshing access token');

        const response = await firstValueFrom(
          this.httpService.post(
            `${this.baseUrl}/api/v1/tokens/refresh`,
            { refresh_token: refreshToken },
            {
              timeout: 5000,
              headers: {
                'Content-Type': 'application/json',
              },
            },
          ),
        );

        const data = response.data;
        
        return {
          access_token: data.access_token,
          refresh_token: data.refresh_token,
          expires_in: data.expires_in,
          token_type: data.token_type,
          scope: data.scope,
        };
      },
      {
        fallback: () => {
          throw new Error('Token refresh service unavailable');
        },
      },
    );
  }

  /**
   * Get user's active sessions
   */
  async getUserSessions(userId: string): Promise<{
    sessions: Array<{
      sessionId: string;
      deviceInfo: {
        userAgent: string;
        ipAddress: string;
        deviceType: 'DESKTOP' | 'MOBILE' | 'TABLET' | 'UNKNOWN';
      };
      createdAt: Date;
      lastActivityAt: Date;
      expiresAt: Date;
      isCurrentSession: boolean;
    }>;
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'getUserSessions',
      async () => {
        this.logger.log(`Getting sessions for user ${userId}`);

        const response = await firstValueFrom(
          this.httpService.get(`${this.baseUrl}/api/v1/users/${userId}/sessions`, {
            timeout: 5000,
            headers: {
              'Accept': 'application/json',
            },
          }),
        );

        const data = response.data;
        
        return {
          sessions: data.sessions.map((session: any) => ({
            sessionId: session.sessionId,
            deviceInfo: session.deviceInfo,
            createdAt: new Date(session.createdAt),
            lastActivityAt: new Date(session.lastActivityAt),
            expiresAt: new Date(session.expiresAt),
            isCurrentSession: session.isCurrentSession,
          })),
        };
      },
      {
        fallback: () => ({
          sessions: [],
        }),
      },
    );
  }

  /**
   * Terminate specific session
   */
  async terminateSession(userId: string, sessionId: string): Promise<{
    success: boolean;
    message?: string;
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'terminateSession',
      async () => {
        this.logger.log(`Terminating session ${sessionId} for user ${userId}`);

        const response = await firstValueFrom(
          this.httpService.delete(
            `${this.baseUrl}/api/v1/users/${userId}/sessions/${sessionId}`,
            {
              timeout: 5000,
              headers: {
                'Accept': 'application/json',
              },
            },
          ),
        );

        const data = response.data;
        
        return {
          success: data.success,
          message: data.message,
        };
      },
      {
        fallback: () => ({
          success: false,
          message: 'Service temporarily unavailable',
        }),
      },
    );
  }

  /**
   * Check if user has specific permissions
   */
  async checkPermissions(userId: string, permissions: string[]): Promise<{
    userId: string;
    permissions: Array<{
      permission: string;
      granted: boolean;
    }>;
    allGranted: boolean;
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'checkPermissions',
      async () => {
        this.logger.log(`Checking permissions for user ${userId}: ${permissions.join(', ')}`);

        const response = await firstValueFrom(
          this.httpService.post(
            `${this.baseUrl}/api/v1/users/${userId}/permissions/check`,
            { permissions },
            {
              timeout: 3000,
              headers: {
                'Content-Type': 'application/json',
              },
            },
          ),
        );

        const data = response.data;
        
        return {
          userId: data.userId,
          permissions: data.permissions,
          allGranted: data.allGranted,
        };
      },
      {
        fallback: () => ({
          userId,
          permissions: permissions.map(permission => ({
            permission,
            granted: false, // Fail closed for security
          })),
          allGranted: false,
        }),
      },
    );
  }

  /**
   * Get authentication configuration and settings
   */
  async getAuthConfig(): Promise<{
    mfaEnabled: boolean;
    sessionTimeout: number;
    maxConcurrentSessions: number;
    passwordPolicy: {
      minLength: number;
      requireSpecialChars: boolean;
      requireNumbers: boolean;
      requireUppercase: boolean;
    };
    supportedLoginMethods: string[];
  }> {
    return this.resilienceService.executeWithResilience(
      this.serviceName,
      'getAuthConfig',
      async () => {
        this.logger.log('Getting authentication configuration');

        const response = await firstValueFrom(
          this.httpService.get(`${this.baseUrl}/api/v1/config/auth`, {
            timeout: 3000,
            headers: {
              'Accept': 'application/json',
            },
          }),
        );

        const data = response.data;
        
        return {
          mfaEnabled: data.mfaEnabled,
          sessionTimeout: data.sessionTimeout,
          maxConcurrentSessions: data.maxConcurrentSessions,
          passwordPolicy: data.passwordPolicy,
          supportedLoginMethods: data.supportedLoginMethods,
        };
      },
      {
        fallback: () => ({
          mfaEnabled: false,
          sessionTimeout: 3600, // 1 hour default
          maxConcurrentSessions: 5,
          passwordPolicy: {
            minLength: 8,
            requireSpecialChars: true,
            requireNumbers: true,
            requireUppercase: true,
          },
          supportedLoginMethods: ['password'],
        }),
      },
    );
  }
}