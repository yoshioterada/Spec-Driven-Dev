import { Test, TestingModule } from '@nestjs/testing';
import { HealthController } from './health.controller';
import { RedisService } from '../redis/redis.service';

describe('HealthController', () => {
  let controller: HealthController;
  let redisService: RedisService;

  beforeEach(async () => {
    const mockRedisService = {
      get: jest.fn().mockResolvedValue(null),
    };

    const module: TestingModule = await Test.createTestingModule({
      controllers: [HealthController],
      providers: [
        {
          provide: RedisService,
          useValue: mockRedisService,
        },
      ],
    }).compile();

    controller = module.get<HealthController>(HealthController);
    redisService = module.get<RedisService>(RedisService);
  });

  it('should be defined', () => {
    expect(controller).toBeDefined();
  });

  describe('getHealth', () => {
    it('should return health status with UP status', async () => {
      const result = await controller.getHealth();
      
      expect(result).toBeDefined();
      expect(result.status).toBe('UP');
      expect(result.service).toBe('frontend-bff');
      expect(result.version).toBeDefined();
      expect(result.timestamp).toBeDefined();
    });

    it('should include dependency status', async () => {
      const result = await controller.getHealth();
      
      expect(result.dependencies).toBeDefined();
      expect(result.dependencies.redis).toBeDefined();
      expect(result.dependencies.serviceBus).toBeDefined();
    });

    it('should include metadata', async () => {
      const result = await controller.getHealth();
      
      expect(result.metadata).toBeDefined();
      expect(result.metadata.nodeVersion).toBeDefined();
      expect(result.metadata.platform).toBeDefined();
      expect(result.metadata.uptime).toBeGreaterThanOrEqual(0);
    });
  });
});
