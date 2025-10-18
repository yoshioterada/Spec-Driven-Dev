import { Injectable, Logger, Inject } from '@nestjs/common';
import { FeatureFlagsService } from '../../feature-flags/feature-flags.service';
import { ISupportClient, IInventoryClient } from '../../clients/downstream-client.interface';
import {
  SUPPORT_CLIENT_TOKEN,
  INVENTORY_CLIENT_TOKEN,
} from '../../clients/downstream-client.tokens';

/**
 * Admin Operations Application Service
 * Orchestrates admin console operations and dashboard queries
 * As specified in Section 7.2.2 of the design document
 */
@Injectable()
export class AdminOperationsAppService {
  private readonly logger = new Logger(AdminOperationsAppService.name);

  constructor(
    private readonly featureFlagsService: FeatureFlagsService,
    @Inject(SUPPORT_CLIENT_TOKEN) private readonly supportClient: ISupportClient,
    @Inject(INVENTORY_CLIENT_TOKEN) private readonly inventoryClient: IInventoryClient,
  ) {}

  /**
   * Get operations dashboard with KPIs
   */
  async getOperationsDashboard(adminUserId: string) {
    // Phase 3: Placeholder, will be connected to downstream services
    return {
      kpis: {
        totalOrders: 1250,
        pendingShipments: 42,
        activeSupportCases: 15,
        lowStockItems: 8,
        activeUsers: 523,
      },
      recentActivity: {
        orders: {
          last24h: 87,
          trend: '+12%',
        },
        returns: {
          last24h: 5,
          trend: '-3%',
        },
      },
      alerts: {
        critical: 2,
        warning: 5,
        info: 12,
      },
    };
  }

  /**
   * Get support case queues
   */
  async getCaseQueues() {
    this.logger.log('Fetching case queues from Support service');
    return await this.supportClient.getCaseQueues();
  }

  /**
   * Get inventory alerts
   */
  async getInventoryAlerts() {
    this.logger.log('Fetching inventory alerts from Inventory service');
    return await this.inventoryClient.getInventoryAlerts();
  }

  /**
   * Revoke user session (admin action)
   */
  async revokeUserSession(adminUserId: string, targetUserId: string, reason: string) {
    this.logger.log(
      `Admin ${adminUserId} revoking session for user ${targetUserId}: ${reason}`,
    );

    // Phase 3: Will implement dual-approval workflow and outbox event
    return {
      status: 'ACCEPTED',
      message: 'Session revocation queued',
      targetUserId,
      initiatedBy: adminUserId,
      reason,
      requiresApproval: false, // Will be true for staff role
    };
  }

  /**
   * Evaluate feature flags for admin persona
   */
  async evaluateFeatureFlags(roles: string[], scopes: string[]) {
    const persona = roles.includes('admin') ? 'admin' : 'staff';
    
    // Get all flags from feature flags service
    const allFlags = this.featureFlagsService.getAllFlags();

    return {
      flags: allFlags,
      persona,
      evaluatedAt: new Date().toISOString(),
    };
  }
}
