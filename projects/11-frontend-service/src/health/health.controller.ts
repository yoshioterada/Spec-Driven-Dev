import { Controller, Get } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiResponse } from '@nestjs/swagger';
import { Public } from '../auth/decorators/public.decorator';
import { RedisService } from '../redis/redis.service';

/**
 * Health check controller implementing /api/v1/common/health endpoint
 * as specified in Section 6.3 of the design document.
 */
@ApiTags('health')
@Controller('api/v1/common')
export class HealthController {
  constructor(private readonly redisService: RedisService) {}

  @Public()
  @Get('health')
  @ApiOperation({ summary: 'Health check with dependency matrix' })
  @ApiResponse({
    status: 200,
    description: 'Service health status with dependencies',
    schema: {
      example: {
        status: 'UP',
        service: 'frontend-bff',
        version: '0.1.0',
        timestamp: '2025-10-18T03:00:00.000Z',
        dependencies: {
          redis: { status: 'UP' },
          serviceBus: { status: 'NOT_CONFIGURED' },
        },
        metadata: {
          nodeVersion: 'v20.19.5',
          platform: 'linux',
          uptime: 123.456,
        },
      },
    },
  })
  async getHealth() {
    // Check Redis connection
    let redisStatus = { status: 'DOWN', message: 'Unable to connect' };
    try {
      await this.redisService.get('health:check');
      redisStatus = { status: 'UP', message: 'Connected' };
    } catch (error) {
      redisStatus.message = error.message;
    }

    return {
      status: 'UP',
      service: 'frontend-bff',
      version: process.env.npm_package_version || '0.1.0',
      timestamp: new Date().toISOString(),
      dependencies: {
        redis: redisStatus,
        serviceBus: { status: 'NOT_CONFIGURED', message: 'Service Bus not yet configured' },
      },
      metadata: {
        nodeVersion: process.version,
        platform: process.platform,
        uptime: process.uptime(),
      },
    };
  }
}
