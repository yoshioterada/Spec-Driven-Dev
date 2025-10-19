import { Injectable, Logger } from '@nestjs/common';
import { HttpService } from '@nestjs/axios';
import { Redis } from 'ioredis';
import { Inject } from '@nestjs/common';
import { firstValueFrom, timeout, catchError } from 'rxjs';
import { of } from 'rxjs';

export interface HealthCheck {
  name: string;
  status: 'UP' | 'DOWN' | 'UNKNOWN';
  responseTime?: number;
  error?: string;
  details?: any;
}

export interface DetailedHealth {
  overall: 'UP' | 'DOWN' | 'DEGRADED';
  checks: HealthCheck[];
  dependencies: HealthCheck[];
  system: {
    memory: NodeJS.MemoryUsage;
    uptime: number;
    version: string;
  };
}

/**
 * Health Check Service
 * Provides comprehensive health monitoring for the application and its dependencies
 */
@Injectable()
export class HealthCheckService {
  private readonly logger = new Logger(HealthCheckService.name);

  constructor(
    private readonly httpService: HttpService,
    @Inject('REDIS_CLIENT') private readonly redis: Redis,
  ) {}

  /**
   * Basic health check for load balancers
   */
  async getBasicHealth(): Promise<{ status: string }> {
    try {
      // Check if the application is responding
      const memoryUsage = process.memoryUsage();
      const freeMemoryPercent = (memoryUsage.heapUsed / memoryUsage.heapTotal) * 100;

      // If memory usage is too high, consider unhealthy
      if (freeMemoryPercent > 90) {
        return { status: 'DOWN' };
      }

      return { status: 'UP' };
    } catch (error) {
      this.logger.error('Basic health check failed', { error: error.message });
      return { status: 'DOWN' };
    }
  }

  /**
   * Detailed health check including dependencies
   */
  async getDetailedHealth(): Promise<DetailedHealth> {
    const checks: HealthCheck[] = [];
    const dependencies: HealthCheck[] = [];

    try {
      // Check internal components
      checks.push(await this.checkRedis());
      checks.push(await this.checkMemory());
      checks.push(await this.checkDiskSpace());

      // Check downstream services
      dependencies.push(await this.checkUserManagementService());
      dependencies.push(await this.checkCatalogService());
      dependencies.push(await this.checkInventoryService());
      dependencies.push(await this.checkPaymentService());
      dependencies.push(await this.checkSalesManagementService());

      // Determine overall status
      const allChecks = [...checks, ...dependencies];
      const downCount = allChecks.filter(check => check.status === 'DOWN').length;
      const unknownCount = allChecks.filter(check => check.status === 'UNKNOWN').length;

      let overall: 'UP' | 'DOWN' | 'DEGRADED';
      if (downCount === 0 && unknownCount === 0) {
        overall = 'UP';
      } else if (downCount > 0) {
        overall = 'DOWN';
      } else {
        overall = 'DEGRADED';
      }

      return {
        overall,
        checks,
        dependencies,
        system: {
          memory: process.memoryUsage(),
          uptime: process.uptime(),
          version: process.version,
        },
      };
    } catch (error) {
      this.logger.error('Detailed health check failed', { error: error.message });
      return {
        overall: 'DOWN',
        checks: [],
        dependencies: [],
        system: {
          memory: process.memoryUsage(),
          uptime: process.uptime(),
          version: process.version,
        },
      };
    }
  }

  /**
   * Readiness check for Kubernetes
   */
  async getReadiness(): Promise<{ ready: boolean; checks: HealthCheck[] }> {
    const checks: HealthCheck[] = [];

    // Check essential dependencies for readiness
    checks.push(await this.checkRedis());
    checks.push(await this.checkUserManagementService());
    checks.push(await this.checkCatalogService());

    const ready = checks.every(check => check.status === 'UP');

    return { ready, checks };
  }

  /**
   * Liveness check for Kubernetes
   */
  async getLiveness(): Promise<{ alive: boolean; checks: HealthCheck[] }> {
    const checks: HealthCheck[] = [];

    // Check basic application health
    checks.push(await this.checkMemory());
    checks.push(await this.checkEventLoop());

    const alive = checks.every(check => check.status === 'UP');

    return { alive, checks };
  }

  private async checkRedis(): Promise<HealthCheck> {
    const startTime = Date.now();
    try {
      await this.redis.ping();
      return {
        name: 'redis',
        status: 'UP',
        responseTime: Date.now() - startTime,
      };
    } catch (error) {
      return {
        name: 'redis',
        status: 'DOWN',
        responseTime: Date.now() - startTime,
        error: error.message,
      };
    }
  }

  private async checkMemory(): Promise<HealthCheck> {
    try {
      const memoryUsage = process.memoryUsage();
      const heapUsedPercent = (memoryUsage.heapUsed / memoryUsage.heapTotal) * 100;

      return {
        name: 'memory',
        status: heapUsedPercent < 90 ? 'UP' : 'DOWN',
        details: {
          heapUsedPercent: Math.round(heapUsedPercent * 100) / 100,
          heapUsed: memoryUsage.heapUsed,
          heapTotal: memoryUsage.heapTotal,
        },
      };
    } catch (error) {
      return {
        name: 'memory',
        status: 'DOWN',
        error: error.message,
      };
    }
  }

  private async checkDiskSpace(): Promise<HealthCheck> {
    try {
      // For simplicity, we'll check if we can write to temp
      const fs = require('fs').promises;
      const testFile = '/tmp/health-check-test';
      
      await fs.writeFile(testFile, 'test');
      await fs.unlink(testFile);

      return {
        name: 'disk',
        status: 'UP',
      };
    } catch (error) {
      return {
        name: 'disk',
        status: 'DOWN',
        error: error.message,
      };
    }
  }

  private async checkEventLoop(): Promise<HealthCheck> {
    return new Promise((resolve) => {
      const start = process.hrtime.bigint();
      
      setImmediate(() => {
        const lag = Number(process.hrtime.bigint() - start) / 1000000; // Convert to ms
        
        resolve({
          name: 'event_loop',
          status: lag < 100 ? 'UP' : 'DOWN', // 100ms threshold
          details: {
            lagMs: Math.round(lag * 100) / 100,
          },
        });
      });
    });
  }

  private async checkUserManagementService(): Promise<HealthCheck> {
    return this.checkHttpService(
      'user_management',
      `${process.env.USER_MANAGEMENT_BASE_URL || 'http://localhost:8082'}/actuator/health`,
      3000
    );
  }

  private async checkCatalogService(): Promise<HealthCheck> {
    return this.checkHttpService(
      'catalog',
      `${process.env.CATALOG_BASE_URL || 'http://localhost:8083'}/actuator/health`,
      3000
    );
  }

  private async checkInventoryService(): Promise<HealthCheck> {
    return this.checkHttpService(
      'inventory',
      `${process.env.INVENTORY_BASE_URL || 'http://localhost:8084'}/actuator/health`,
      3000
    );
  }

  private async checkPaymentService(): Promise<HealthCheck> {
    return this.checkHttpService(
      'payment',
      `${process.env.PAYMENT_BASE_URL || 'http://localhost:8085'}/actuator/health`,
      3000
    );
  }

  private async checkSalesManagementService(): Promise<HealthCheck> {
    return this.checkHttpService(
      'sales_management',
      `${process.env.SALES_MANAGEMENT_BASE_URL || 'http://localhost:8086'}/actuator/health`,
      3000
    );
  }

  private async checkHttpService(
    name: string,
    url: string,
    timeoutMs: number = 5000
  ): Promise<HealthCheck> {
    const startTime = Date.now();
    
    try {
      const response = await firstValueFrom(
        this.httpService.get(url, {
          timeout: timeoutMs,
          headers: {
            'User-Agent': 'HealthCheck/1.0',
          },
        }).pipe(
          timeout(timeoutMs),
          catchError((error) => of({ status: 500, data: null, error }))
        )
      );

      const responseTime = Date.now() - startTime;

      if (response.status === 200) {
        return {
          name,
          status: 'UP',
          responseTime,
          details: response.data,
        };
      } else {
        return {
          name,
          status: 'DOWN',
          responseTime,
          error: `HTTP ${response.status}`,
        };
      }
    } catch (error) {
      return {
        name,
        status: 'UNKNOWN',
        responseTime: Date.now() - startTime,
        error: error.message,
      };
    }
  }
}