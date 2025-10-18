import { Module } from '@nestjs/common';
import { HttpModule } from '@nestjs/axios';
import { CustomerController } from './customer.controller';
import { CustomerExperienceAppService } from './services/customer-experience-app.service';
import { EdgeCacheRepository } from '../cache/edge-cache.repository';

@Module({
  imports: [HttpModule],
  controllers: [CustomerController],
  providers: [CustomerExperienceAppService, EdgeCacheRepository],
})
export class CustomerModule {}
