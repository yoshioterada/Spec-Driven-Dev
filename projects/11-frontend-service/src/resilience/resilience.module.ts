import { Module, Global } from '@nestjs/common';
import { CircuitBreakerService } from './circuit-breaker.service';
import { RetryService } from './retry.service';
import { FallbackService } from './fallback.service';

@Global()
@Module({
  providers: [CircuitBreakerService, RetryService, FallbackService],
  exports: [CircuitBreakerService, RetryService, FallbackService],
})
export class ResilienceModule {}
