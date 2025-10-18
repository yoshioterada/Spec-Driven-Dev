import { Controller, Get, Post, Body, Param, HttpCode } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiResponse, ApiParam } from '@nestjs/swagger';
import { Roles } from '../auth/decorators/roles.decorator';
import { CurrentUser, UserPayload } from '../auth/decorators/current-user.decorator';
import { AdminOperationsAppService } from './services/admin-operations-app.service';

/**
 * Admin Console Controller
 * Implements admin-facing endpoints for operations and management
 * As specified in Section 6.2 of the design document
 */
@ApiTags('admin')
@Controller('api/v1/admin')
@Roles('admin', 'staff')
export class AdminController {
  constructor(private readonly adminService: AdminOperationsAppService) {}

  @Get('operations/dashboard')
  @ApiOperation({ summary: 'Get operations dashboard KPIs and metrics' })
  @ApiResponse({ status: 200, description: 'Dashboard data retrieved' })
  async getOperationsDashboard(@CurrentUser() user: UserPayload) {
    return this.adminService.getOperationsDashboard(user.userId);
  }

  @Get('cases/queues')
  @ApiOperation({ summary: 'Get support case queue summaries by status' })
  @ApiResponse({ status: 200, description: 'Case queues retrieved' })
  async getCaseQueues(@CurrentUser() user: UserPayload) {
    return this.adminService.getCaseQueues();
  }

  @Get('inventory/alerts')
  @ApiOperation({ summary: 'Get inventory alerts for low stock and expiring reservations' })
  @ApiResponse({ status: 200, description: 'Inventory alerts retrieved' })
  async getInventoryAlerts(@CurrentUser() user: UserPayload) {
    return this.adminService.getInventoryAlerts();
  }

  @Post('sessions/revoke')
  @HttpCode(202)
  @ApiOperation({ summary: 'Revoke user session (dual-approval required for staff)' })
  @ApiResponse({ status: 202, description: 'Session revocation queued' })
  @Roles('admin')
  async revokeSession(
    @CurrentUser() user: UserPayload,
    @Body() body: { targetUserId: string; reason: string },
  ) {
    return this.adminService.revokeUserSession(user.userId, body.targetUserId, body.reason);
  }

  @Get('feature-flags/evaluate')
  @ApiOperation({ summary: 'Evaluate feature flags for current persona and store' })
  @ApiResponse({ status: 200, description: 'Feature flags evaluated' })
  async evaluateFeatureFlags(@CurrentUser() user: UserPayload) {
    return this.adminService.evaluateFeatureFlags(user.roles, user.scopes);
  }
}
