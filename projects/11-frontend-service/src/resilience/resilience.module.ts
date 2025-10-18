import { Module, Global } from '@nestjs/common';
import { CircuitBreakerService } from './circuit-breaker.service';
import { RetryService } from './retry.service';
import { FallbackService } from './fallback.service';
import { EdgeCacheRepository } from '../cache/edge-cache.repository';

@Global()
@Module({
  providers: [CircuitBreakerService, RetryService, FallbackService, EdgeCacheRepository],
  exports: [CircuitBreakerService, RetryService, FallbackService],
})
export class ResilienceModule {}
