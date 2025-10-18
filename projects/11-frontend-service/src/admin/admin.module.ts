import { Module } from '@nestjs/common';
import { AdminController } from './admin.controller';
import { AdminOperationsAppService } from './services/admin-operations-app.service';

@Module({
  controllers: [AdminController],
  providers: [AdminOperationsAppService],
})
export class AdminModule {}
