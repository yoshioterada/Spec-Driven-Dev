import { Module } from '@nestjs/common';
import { CommonController } from './common.controller';
import { CommonService } from './common.service';
import { RedisModule } from '../redis/redis.module';
import { OutboxModule } from '../outbox/outbox.module';

@Module({
  imports: [RedisModule, OutboxModule],
  controllers: [CommonController],
  providers: [CommonService],
  exports: [CommonService],
})
export class CommonModule {}