import { Controller, Get, Post, Query, Headers, HttpCode } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiResponse, ApiQuery, ApiHeader } from '@nestjs/swagger';
import { Roles } from '../auth/decorators/roles.decorator';
import { CurrentUser, UserPayload } from '../auth/decorators/current-user.decorator';
import { CustomerExperienceAppService } from './services/customer-experience-app.service';
import {
  CustomerHomeResponseDto,
  OrderHistoryResponseDto,
  SessionContextResponseDto,
} from './dto/customer-home.dto';

/**
 * Customer Portal Controller
 * Implements customer-facing aggregation endpoints
 * As specified in Section 6.1 of the design document
 */
@ApiTags('customer')
@Controller('api/v1/customer')
@Roles('customer')
export class CustomerController {
  constructor(private readonly customerService: CustomerExperienceAppService) {}

  @Get('home')
  @ApiOperation({ summary: 'Get aggregated home payload with recommendations and loyalty info' })
  @ApiResponse({ status: 200, description: 'Home data retrieved', type: CustomerHomeResponseDto })
  @ApiHeader({ name: 'Idempotency-Key', required: false })
  async getHome(
    @CurrentUser() user: UserPayload,
    @Headers('idempotency-key') idempotencyKey?: string,
  ): Promise<CustomerHomeResponseDto> {
    return this.customerService.composeHomeResponse(
      user.userId,
      'customer',
      idempotencyKey,
    ) as any;
  }

  @Get('orders')
  @ApiOperation({ summary: 'Get paginated order history' })
  @ApiResponse({
    status: 200,
    description: 'Order history retrieved',
    type: OrderHistoryResponseDto,
  })
  @ApiQuery({ name: 'cursor', required: false, description: 'Pagination cursor' })
  @ApiQuery({ name: 'limit', required: false, description: 'Results per page (max 50)' })
  async getOrders(
    @CurrentUser() user: UserPayload,
    @Query('cursor') cursor?: string,
    @Query('limit') limit?: number,
  ): Promise<OrderHistoryResponseDto> {
    const maxLimit = Math.min(limit || 10, 50);
    return this.customerService.composeOrderHistory(user.userId, cursor, maxLimit);
  }

  @Get('sessions/context')
  @ApiOperation({ summary: 'Get current session context and feature flags' })
  @ApiResponse({
    status: 200,
    description: 'Session context retrieved',
    type: SessionContextResponseDto,
  })
  async getSessionContext(@CurrentUser() user: UserPayload): Promise<SessionContextResponseDto> {
    return this.customerService.getSessionContext(user.userId, user.roles, user.scopes);
  }

  @Post('sessions/invalidate')
  @HttpCode(202)
  @ApiOperation({ summary: 'Logout - invalidate current session' })
  @ApiResponse({ status: 202, description: 'Session invalidation queued' })
  @ApiHeader({ name: 'Idempotency-Key', required: true })
  async invalidateSession(
    @CurrentUser() user: UserPayload,
    @Headers('idempotency-key') idempotencyKey: string,
  ) {
    // Phase 2: Basic implementation, will be enhanced with outbox in later commits
    return {
      status: 'ACCEPTED',
      message: 'Session invalidation queued',
      userId: user.userId,
      traceId: idempotencyKey,
    };
  }

  @Get('notifications/badges')
  @ApiOperation({ summary: 'Get unread notification badge counts' })
  @ApiResponse({ status: 200, description: 'Badge counts retrieved' })
  async getBadges(@CurrentUser() user: UserPayload) {
    // Phase 2: Placeholder, will be connected to downstream services
    return {
      unreadMessages: 0,
      pendingOrders: 0,
      activeCoupons: 1,
      supportCases: 0,
    };
  }

  @Get('coupons/eligible')
  @ApiOperation({ summary: 'Get list of eligible coupons for customer' })
  @ApiResponse({ status: 200, description: 'Eligible coupons retrieved' })
  @ApiQuery({ name: 'segment', required: false })
  async getEligibleCoupons(
    @CurrentUser() user: UserPayload,
    @Query('segment') segment?: string,
  ) {
    // Phase 2: Placeholder, will be connected to Coupon service
    return {
      coupons: [
        {
          code: 'WINTER20',
          description: '20% off winter gear',
          discount: 0.2,
          expiresAt: new Date(Date.now() + 7 * 24 * 60 * 60 * 1000).toISOString(),
        },
      ],
    };
  }

  @Post('sessions/heartbeat')
  @HttpCode(204)
  @ApiOperation({ summary: 'Extend session validity with heartbeat' })
  @ApiResponse({ status: 204, description: 'Session extended' })
  async heartbeat(@CurrentUser() user: UserPayload) {
    // Phase 2: Placeholder, will implement session TTL extension
    return;
  }
}
