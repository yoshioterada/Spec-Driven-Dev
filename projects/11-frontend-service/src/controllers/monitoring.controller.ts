import { Controller, Get, HttpCode } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiResponse } from '@nestjs/swagger';
import { HealthCheckService } from '../services/health-check.service';

/**
 * Monitoring Controller
 * Provides basic health monitoring endpoints
 */
@ApiTags('monitoring')
@Controller('monitoring')
export class MonitoringController {
  constructor(
    private readonly healthCheckService: HealthCheckService,
  ) {}

  /**
   * Basic health check endpoint
   * Returns simple UP/DOWN status for load balancers
   */
  @Get('health')
  @ApiOperation({ summary: 'Basic health check' })
  @ApiResponse({ status: 200, description: 'Service is healthy' })
  async getHealth() {
    const health = await this.healthCheckService.getBasicHealth();
    return {
      timestamp: new Date().toISOString(),
      service: 'frontend-bff-service',
      version: process.env.APP_VERSION || '1.0.0',
      uptime: process.uptime(),
      ...health,
    };
  }

  /**
   * Detailed health check with dependencies
   * Returns comprehensive health information including downstream services
   */
  @Get('health/detailed')
  @ApiOperation({ summary: 'Detailed health check with dependencies' })
  @ApiResponse({ status: 200, description: 'Detailed health information' })
  async getDetailedHealth() {
    const detailedHealth = await this.healthCheckService.getDetailedHealth();
    
    return {
      timestamp: new Date().toISOString(),
      service: 'frontend-bff-service',
      version: process.env.APP_VERSION || '1.0.0',
      ...detailedHealth,
    };
  }

  /**
   * Kubernetes readiness probe
   * Checks if service is ready to receive traffic
   */
  @Get('ready')
  @ApiOperation({ summary: 'Readiness probe for Kubernetes' })
  @ApiResponse({ status: 200, description: 'Service is ready' })
  @HttpCode(200)
  async getReadiness() {
    const readiness = await this.healthCheckService.getReadiness();
    
    return {
      ready: readiness.ready,
      timestamp: new Date().toISOString(),
      checks: readiness.checks,
    };
  }

  /**
   * Kubernetes liveness probe
   * Checks if service is alive and functioning
   */
  @Get('live')
  @ApiOperation({ summary: 'Liveness probe for Kubernetes' })
  @ApiResponse({ status: 200, description: 'Service is alive' })
  @HttpCode(200)
  async getLiveness() {
    const liveness = await this.healthCheckService.getLiveness();
    
    return {
      alive: liveness.alive,
      timestamp: new Date().toISOString(),
      checks: liveness.checks,
    };
  }

  /**
   * Application information
   * Returns basic application metadata
   */
  @Get('info')
  @ApiOperation({ summary: 'Application information' })
  @ApiResponse({ status: 200, description: 'Application information' })
  async getInfo() {
    return {
      name: 'frontend-bff-service',
      version: process.env.APP_VERSION || '1.0.0',
      description: 'Frontend Backend-for-Frontend service for ski shop platform',
      environment: process.env.NODE_ENV || 'development',
      nodeVersion: process.version,
      platform: process.platform,
      architecture: process.arch,
      uptime: process.uptime(),
      timestamp: new Date().toISOString(),
    };
  }
}