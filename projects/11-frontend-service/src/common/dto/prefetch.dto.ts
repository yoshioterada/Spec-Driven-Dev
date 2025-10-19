import { ApiProperty } from '@nestjs/swagger';

export class PrefetchResponseDto {
  @ApiProperty({
    description: 'Request status',
    example: 'accepted',
  })
  status: string;

  @ApiProperty({
    description: 'Trace ID for request tracking',
    example: '01H2QZ6Z9X1ABC123DEF456GHI',
  })
  traceId: string;

  @ApiProperty({
    description: 'Target route',
    example: '/customer/home',
  })
  route: string;

  @ApiProperty({
    description: 'User persona',
    enum: ['customer', 'admin'],
    example: 'customer',
  })
  persona: 'customer' | 'admin';

  @ApiProperty({
    description: 'Estimated completion time in milliseconds',
    example: 500,
  })
  estimatedCompletionMs: number;
}

export class HealthStatusDto {
  @ApiProperty({
    description: 'Service health status',
    example: 'healthy',
  })
  status: string;

  @ApiProperty({
    description: 'Service version',
    example: '1.0.0',
  })
  version: string;

  @ApiProperty({
    description: 'Downstream service dependencies',
  })
  dependencies: {
    [serviceName: string]: {
      status: 'healthy' | 'degraded' | 'unhealthy';
      responseTime?: number;
      lastCheck: Date;
    };
  };

  @ApiProperty({
    description: 'Build metadata',
  })
  build: {
    timestamp: Date;
    commit?: string;
    branch?: string;
  };
}