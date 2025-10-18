import { Module } from '@nestjs/common';
import { AdminController } from './admin.controller';
import { AdminOperationsAppService } from './services/admin-operations-app.service';
import { DownstreamClientsModule } from '../clients/downstream-clients.module';
import { FeatureFlagsModule } from '../feature-flags/feature-flags.module';

@Module({
  imports: [DownstreamClientsModule, FeatureFlagsModule],
  controllers: [AdminController],
  providers: [AdminOperationsAppService],
})
export class AdminModule {}
