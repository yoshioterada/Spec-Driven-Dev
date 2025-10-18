import { Test, TestingModule } from '@nestjs/testing';
import { SseGateway } from './sse.gateway';
import { MetricsService } from '../observability/metrics.service';

describe('SseGateway', () => {
  let gateway: SseGateway;

  beforeEach(async () => {
    const mockMetricsService = {
      incrementSseConnections: jest.fn(),
      decrementSseConnections: jest.fn(),
      setSseActiveConnections: jest.fn(),
    };

    const module: TestingModule = await Test.createTestingModule({
      providers: [
        SseGateway,
        {
          provide: MetricsService,
          useValue: mockMetricsService,
        },
      ],
    }).compile();

    gateway = module.get<SseGateway>(SseGateway);
  });

  it('should be defined', () => {
    expect(gateway).toBeDefined();
  });

  describe('subscribe', () => {
    it('should create SSE subscription', () => {
      const userId = 'test-user';
      const observable = gateway.subscribe(userId);

      expect(observable).toBeDefined();
      
      // Just verify observable is created, don't wait for emission
      const subscription = observable.subscribe();
      subscription.unsubscribe();
    });

    it('should limit connections per user', () => {
      const userId = 'test-user-limit';

      // Create max connections
      const subscriptions: Array<{ unsubscribe: () => void }> = [];
      for (let i = 0; i < 5; i++) {
        const sub = gateway.subscribe(userId).subscribe();
        subscriptions.push(sub);
      }

      // Try to create one more (should fail)
      let errorOccurred = false;
      gateway.subscribe(userId).subscribe({
        error: (err) => {
          errorOccurred = true;
          expect(err.statusCode).toBe(429);
        },
      });

      subscriptions.forEach((sub) => sub.unsubscribe());
      expect(errorOccurred).toBe(true);
    });
  });

  describe('sendToUser', () => {
    it('should send message to specific user', (done) => {
      const userId = 'test-user-send';
      const channel = 'test-channel';
      const data = { message: 'Hello' };

      const observable = gateway.subscribe(userId, channel);

      const subscription = observable.subscribe({
        next: (message) => {
          if (message.data.type === channel) {
            expect(message.data.payload).toEqual(data);
            subscription.unsubscribe();
            clearTimeout(timer);
            done();
          }
        },
        error: (err) => {
          subscription.unsubscribe();
          clearTimeout(timer);
          done(err);
        },
      });

      // Send message after subscription
      const timer = setTimeout(() => {
        gateway.sendToUser(userId, channel, data);
      }, 100);
    }, 10000); // Increase timeout for async test
  });

  describe('getActiveConnections', () => {
    it('should track active connections', () => {
      const userId = 'test-user-count';
      const sub1 = gateway.subscribe(userId).subscribe();
      const sub2 = gateway.subscribe(userId).subscribe();

      const count = gateway.getActiveConnections();
      expect(count).toBeGreaterThanOrEqual(2);

      sub1.unsubscribe();
      sub2.unsubscribe();
    });
  });
});
