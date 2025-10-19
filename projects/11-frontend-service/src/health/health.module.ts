import { Module } from '@nestjs/common';
import { HttpModule } from '@nestjs/axios';
import { HealthController } from './health.controller';
import { MonitoringController } from '../controllers/monitoring.controller';
import { HealthCheckService } from '../services/health-check.service';
import { MetricsService } from '../services/metrics.service';
import { AdvancedMetricsInterceptor } from '../interceptors/advanced-metrics.interceptor';
import { AdvancedRateLimiterGuard } from '../guards/advanced-rate-limiter.guard';
import { DownstreamClientsModule } from '../clients/downstream-clients.module';
import { RedisModule } from '../redis/redis.module';

@Module({
  imports: [
    HttpModule.register({
      timeout: 5000,
      maxRedirects: 3,
    }),
    DownstreamClientsModule,
    RedisModule,
  ],
  controllers: [HealthController, MonitoringController],
  providers: [
    HealthCheckService,
    MetricsService,
    AdvancedMetricsInterceptor,
    AdvancedRateLimiterGuard,
  ],
  exports: [
    HealthCheckService,
    MetricsService,
    AdvancedMetricsInterceptor,
    AdvancedRateLimiterGuard,
  ],
})
export class HealthModule {}
