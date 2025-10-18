import { Module } from '@nestjs/common';
import {
  MockAuthenticationClient,
  MockSalesClient,
  MockLoyaltyClient,
  MockCouponClient,
  MockAIAdviseClient,
  MockSupportClient,
  MockInventoryClient,
  MockUserClient,
} from './mock-downstream-clients';

/**
 * Downstream Clients Module
 * Provides access to all downstream microservice clients
 * Currently using mock implementations; swap with HTTP clients when services are deployed
 */
@Module({
  providers: [
    // Mock implementations (ready to be swapped with real HTTP clients)
    { provide: 'IAuthenticationClient', useClass: MockAuthenticationClient },
    { provide: 'ISalesClient', useClass: MockSalesClient },
    { provide: 'ILoyaltyClient', useClass: MockLoyaltyClient },
    { provide: 'ICouponClient', useClass: MockCouponClient },
    { provide: 'IAIAdviseClient', useClass: MockAIAdviseClient },
    { provide: 'ISupportClient', useClass: MockSupportClient },
    { provide: 'IInventoryClient', useClass: MockInventoryClient },
    { provide: 'IUserClient', useClass: MockUserClient },
  ],
  exports: [
    'IAuthenticationClient',
    'ISalesClient',
    'ILoyaltyClient',
    'ICouponClient',
    'IAIAdviseClient',
    'ISupportClient',
    'IInventoryClient',
    'IUserClient',
  ],
})
export class DownstreamClientsModule {}
