import { Test, TestingModule } from '@nestjs/testing';
import { HealthController } from './health.controller';

describe('HealthController', () => {
  let controller: HealthController;

  beforeEach(async () => {
    const module: TestingModule = await Test.createTestingModule({
      controllers: [HealthController],
    }).compile();

    controller = module.get<HealthController>(HealthController);
  });

  it('should be defined', () => {
    expect(controller).toBeDefined();
  });

  describe('getHealth', () => {
    it('should return health status with UP status', () => {
      const result = controller.getHealth();
      
      expect(result).toBeDefined();
      expect(result.status).toBe('UP');
      expect(result.service).toBe('frontend-bff');
      expect(result.version).toBeDefined();
      expect(result.timestamp).toBeDefined();
    });

    it('should include dependency status', () => {
      const result = controller.getHealth();
      
      expect(result.dependencies).toBeDefined();
      expect(result.dependencies.redis).toBeDefined();
      expect(result.dependencies.serviceBus).toBeDefined();
    });

    it('should include metadata', () => {
      const result = controller.getHealth();
      
      expect(result.metadata).toBeDefined();
      expect(result.metadata.nodeVersion).toBeDefined();
      expect(result.metadata.platform).toBeDefined();
      expect(result.metadata.uptime).toBeGreaterThanOrEqual(0);
    });
  });
});
