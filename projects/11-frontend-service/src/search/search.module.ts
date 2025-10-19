import { Module } from '@nestjs/common';
import { SearchController } from './search.controller';
import { SearchService } from './search.service';
import { CacheModule } from '../cache/cache.module';
import { DownstreamClientsModule } from '../clients/downstream-clients.module';

/**
 * Search Module
 * Provides advanced search functionality with personalization
 * As specified in Section 7.3 of the design document
 */
@Module({
  imports: [
    CacheModule,
    DownstreamClientsModule,
  ],
  controllers: [SearchController],
  providers: [SearchService],
  exports: [SearchService],
})
export class SearchModule {}