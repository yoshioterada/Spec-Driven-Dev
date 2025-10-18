import { Test, TestingModule } from '@nestjs/testing';
import { CustomerController } from './customer.controller';
import { CustomerExperienceAppService } from './services/customer-experience-app.service';

describe('CustomerController', () => {
  let controller: CustomerController;
  let service: CustomerExperienceAppService;

  beforeEach(async () => {
    const mockService = {
      composeHomeResponse: jest.fn().mockResolvedValue({
        data: {
          userId: 'test-user',
          recommendations: [],
          recentOrders: [],
          loyaltyPoints: 0,
          activeCoupons: [],
        },
        meta: {
          cached: false,
        },
      }),
      composeOrderHistory: jest.fn().mockResolvedValue({
        orders: [],
        pagination: { cursor: null, hasMore: false, total: 0 },
      }),
      getSessionContext: jest.fn().mockResolvedValue({
        session: {
          userId: 'test-user',
          roles: ['customer'],
          scopes: ['customer.api'],
          expiresAt: new Date(),
        },
        featureFlags: {},
      }),
    };

    const module: TestingModule = await Test.createTestingModule({
      controllers: [CustomerController],
      providers: [
        {
          provide: CustomerExperienceAppService,
          useValue: mockService,
        },
      ],
    }).compile();

    controller = module.get<CustomerController>(CustomerController);
    service = module.get<CustomerExperienceAppService>(CustomerExperienceAppService);
  });

  it('should be defined', () => {
    expect(controller).toBeDefined();
  });

  describe('getHome', () => {
    it('should return aggregated home data', async () => {
      const mockUser = {
        userId: 'test-user',
        roles: ['customer'],
        scopes: ['customer.api'],
        email: 'test@example.com',
        aud: 'frontend-bff',
        iss: 'test',
      };

      const result = await controller.getHome(mockUser);

      expect(result).toBeDefined();
      expect(result.data.userId).toBe('test-user');
      expect(result.meta).toBeDefined();
      expect(service.composeHomeResponse).toHaveBeenCalledWith('test-user', 'customer', undefined);
    });
  });

  describe('getOrders', () => {
    it('should return order history', async () => {
      const mockUser = {
        userId: 'test-user',
        roles: ['customer'],
        scopes: ['customer.api'],
        email: 'test@example.com',
        aud: 'frontend-bff',
        iss: 'test',
      };

      const result = await controller.getOrders(mockUser);

      expect(result).toBeDefined();
      expect(result.orders).toBeDefined();
      expect(result.pagination).toBeDefined();
      expect(service.composeOrderHistory).toHaveBeenCalled();
    });
  });

  describe('getSessionContext', () => {
    it('should return session context', async () => {
      const mockUser = {
        userId: 'test-user',
        roles: ['customer'],
        scopes: ['customer.api'],
        email: 'test@example.com',
        aud: 'frontend-bff',
        iss: 'test',
      };

      const result = await controller.getSessionContext(mockUser);

      expect(result).toBeDefined();
      expect(result.session).toBeDefined();
      expect(result.featureFlags).toBeDefined();
    });
  });
});
