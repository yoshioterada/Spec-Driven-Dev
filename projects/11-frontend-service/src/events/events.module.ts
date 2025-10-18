import { Module } from '@nestjs/common';
import { EventConsumerService } from './event-consumer.service';
import { SseModule } from '../sse/sse.module';
import { EdgeCacheRepository } from '../cache/edge-cache.repository';

@Module({
  imports: [SseModule],
  providers: [EventConsumerService, EdgeCacheRepository],
  exports: [EventConsumerService],
})
export class EventsModule {}
