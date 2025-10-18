import { Test, TestingModule } from '@nestjs/testing';
import { AdminController } from './admin.controller';
import { AdminOperationsAppService } from './services/admin-operations-app.service';

describe('AdminController', () => {
  let controller: AdminController;
  let service: AdminOperationsAppService;

  beforeEach(async () => {
    const mockService = {
      getOperationsDashboard: jest.fn().mockResolvedValue({
        kpis: { totalOrders: 1250 },
      }),
      getCaseQueues: jest.fn().mockResolvedValue({
        queues: [],
      }),
      getInventoryAlerts: jest.fn().mockResolvedValue({
        alerts: [],
      }),
      revokeUserSession: jest.fn().mockResolvedValue({
        status: 'ACCEPTED',
      }),
      evaluateFeatureFlags: jest.fn().mockResolvedValue({
        flags: {},
      }),
    };

    const module: TestingModule = await Test.createTestingModule({
      controllers: [AdminController],
      providers: [
        {
          provide: AdminOperationsAppService,
          useValue: mockService,
        },
      ],
    }).compile();

    controller = module.get<AdminController>(AdminController);
    service = module.get<AdminOperationsAppService>(AdminOperationsAppService);
  });

  it('should be defined', () => {
    expect(controller).toBeDefined();
  });

  describe('getOperationsDashboard', () => {
    it('should return dashboard data', async () => {
      const mockUser = {
        userId: 'admin-001',
        roles: ['admin'],
        scopes: ['admin.api'],
        email: 'admin@example.com',
        aud: 'frontend-bff',
        iss: 'test',
      };

      const result = await controller.getOperationsDashboard(mockUser);

      expect(result).toBeDefined();
      expect(result.kpis).toBeDefined();
      expect(service.getOperationsDashboard).toHaveBeenCalledWith('admin-001');
    });
  });

  describe('revokeSession', () => {
    it('should revoke user session', async () => {
      const mockUser = {
        userId: 'admin-001',
        roles: ['admin'],
        scopes: ['admin.api'],
        email: 'admin@example.com',
        aud: 'frontend-bff',
        iss: 'test',
      };

      const body = {
        targetUserId: 'user-123',
        reason: 'Security violation',
      };

      const result = await controller.revokeSession(mockUser, body);

      expect(result).toBeDefined();
      expect(result.status).toBe('ACCEPTED');
      expect(service.revokeUserSession).toHaveBeenCalledWith(
        'admin-001',
        'user-123',
        'Security violation',
      );
    });
  });
});
