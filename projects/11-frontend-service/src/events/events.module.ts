import { Module } from '@nestjs/common';
import { EventConsumerService } from './event-consumer.service';
import { SseModule } from '../sse/sse.module';

@Module({
  imports: [SseModule],
  providers: [EventConsumerService],
})
export class EventsModule {}
