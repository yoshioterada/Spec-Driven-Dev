import { ApiProperty } from '@nestjs/swagger';

export class CustomerHomeResponseDto {
  @ApiProperty({
    description: 'Aggregated home page data',
    example: {
      userId: 'user-123',
      recommendations: [],
      recentOrders: [],
      loyaltyPoints: 0,
      activeCoupons: [],
    },
  })
  data: {
    userId: string;
    recommendations: any[];
    recentOrders: any[];
    loyaltyPoints: number;
    activeCoupons: any[];
  };

  @ApiProperty({ description: 'Cache metadata' })
  meta: {
    cached: boolean;
    cacheAge?: number;
    etag?: string;
  };
}

export class OrderHistoryResponseDto {
  @ApiProperty({ description: 'List of orders' })
  orders: any[];

  @ApiProperty({ description: 'Pagination metadata' })
  pagination: {
    cursor?: string;
    hasMore: boolean;
    total?: number;
  };
}

export class SessionContextResponseDto {
  @ApiProperty({ description: 'Session information' })
  session: {
    userId: string;
    roles: string[];
    scopes: string[];
    deviceHash?: string;
    expiresAt: Date;
  };

  @ApiProperty({ description: 'Active feature flags' })
  featureFlags: Record<string, boolean>;
}
