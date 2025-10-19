import { Module, MiddlewareConsumer, RequestMethod } from '@nestjs/common';
import { ConfigModule } from '@nestjs/config';
import { APP_GUARD, APP_INTERCEPTOR } from '@nestjs/core';
import { HealthModule } from './health/health.module';
import { AuthModule } from './auth/auth.module';
import { RedisModule } from './redis/redis.module';
import { CustomerModule } from './customer/customer.module';
import { AdminModule } from './admin/admin.module';
import { SseModule } from './sse/sse.module';
import { EventsModule } from './events/events.module';
import { ObservabilityModule } from './observability/observability.module';
import { ResilienceModule } from './resilience/resilience.module';
import { FeatureFlagsModule } from './feature-flags/feature-flags.module';
import { OutboxModule } from './outbox/outbox.module';
import { CommonModule } from './common/common.module';
import { SearchModule } from './search/search.module';
import { DownstreamClientsModule } from './clients/downstream-clients.module';
import { JwtAuthGuard } from './auth/guards/jwt-auth.guard';
import { RolesGuard } from './auth/guards/roles.guard';
import { MetricsInterceptor } from './observability/metrics.interceptor';
import { AdvancedMetricsInterceptor } from './interceptors/advanced-metrics.interceptor';
import { AdvancedRateLimiterGuard } from './guards/advanced-rate-limiter.guard';
import { SecurityHeadersMiddleware } from './middleware/security-headers.middleware';
import { ProductsController } from './controllers/products.controller';
import { SimpleProductsService } from './services/simple-products.service';

@Module({
  imports: [
    ConfigModule.forRoot({
      isGlobal: true,
      envFilePath: ['.env.local', '.env'],
    }),
    AuthModule,
    RedisModule,
    ObservabilityModule,
    ResilienceModule,
    FeatureFlagsModule,
    OutboxModule,
    CommonModule,
    SearchModule,
    DownstreamClientsModule, // This provides the inventory and catalog clients
    HealthModule,
    CustomerModule,
    AdminModule,
    SseModule,
    EventsModule,
  ],
  controllers: [ProductsController],
  providers: [
    SimpleProductsService,
    {
      provide: APP_GUARD,
      useClass: JwtAuthGuard,
    },
    {
      provide: APP_GUARD,
      useClass: RolesGuard,
    },
    // Temporarily disable rate limiter until Fastify compatibility is fixed
    // {
    //   provide: APP_GUARD,
    //   useClass: AdvancedRateLimiterGuard,
    // },
    {
      provide: APP_INTERCEPTOR,
      useClass: MetricsInterceptor,
    },
    {
      provide: APP_INTERCEPTOR,
      useClass: AdvancedMetricsInterceptor, // 高度なメトリクス収集
    },
  ],
})
export class AppModule {
  configure(consumer: MiddlewareConsumer) {
    consumer
      .apply(SecurityHeadersMiddleware)
      .forRoutes({ path: '*', method: RequestMethod.ALL });
  }
}
