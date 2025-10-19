import { Module } from '@nestjs/common';
import { EdgeCacheRepository } from './edge-cache.repository';
import { RedisModule } from '../redis/redis.module';
import { ObservabilityModule } from '../observability/observability.module';

@Module({
  imports: [RedisModule, ObservabilityModule],
  providers: [EdgeCacheRepository],
  exports: [EdgeCacheRepository],
})
export class CacheModule {}