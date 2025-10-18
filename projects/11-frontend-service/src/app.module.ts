import { Module } from '@nestjs/common';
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
import { JwtAuthGuard } from './auth/guards/jwt-auth.guard';
import { RolesGuard } from './auth/guards/roles.guard';
import { MetricsInterceptor } from './observability/metrics.interceptor';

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
    HealthModule,
    CustomerModule,
    AdminModule,
    SseModule,
    EventsModule,
  ],
  providers: [
    {
      provide: APP_GUARD,
      useClass: JwtAuthGuard,
    },
    {
      provide: APP_GUARD,
      useClass: RolesGuard,
    },
    {
      provide: APP_INTERCEPTOR,
      useClass: MetricsInterceptor,
    },
  ],
})
export class AppModule {}
