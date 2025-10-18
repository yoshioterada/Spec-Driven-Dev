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
import {
  AUTHENTICATION_CLIENT_TOKEN,
  SALES_CLIENT_TOKEN,
  LOYALTY_CLIENT_TOKEN,
  COUPON_CLIENT_TOKEN,
  AI_ADVISE_CLIENT_TOKEN,
  SUPPORT_CLIENT_TOKEN,
  INVENTORY_CLIENT_TOKEN,
  USER_CLIENT_TOKEN,
} from './downstream-client.tokens';

/**
 * Downstream Clients Module
 * Provides access to all downstream microservice clients
 * Currently using mock implementations; swap with HTTP clients when services are deployed
 */
@Module({
  providers: [
    // Mock implementations (ready to be swapped with real HTTP clients)
    { provide: AUTHENTICATION_CLIENT_TOKEN, useClass: MockAuthenticationClient },
    { provide: SALES_CLIENT_TOKEN, useClass: MockSalesClient },
    { provide: LOYALTY_CLIENT_TOKEN, useClass: MockLoyaltyClient },
    { provide: COUPON_CLIENT_TOKEN, useClass: MockCouponClient },
    { provide: AI_ADVISE_CLIENT_TOKEN, useClass: MockAIAdviseClient },
    { provide: SUPPORT_CLIENT_TOKEN, useClass: MockSupportClient },
    { provide: INVENTORY_CLIENT_TOKEN, useClass: MockInventoryClient },
    { provide: USER_CLIENT_TOKEN, useClass: MockUserClient },
  ],
  exports: [
    AUTHENTICATION_CLIENT_TOKEN,
    SALES_CLIENT_TOKEN,
    LOYALTY_CLIENT_TOKEN,
    COUPON_CLIENT_TOKEN,
    AI_ADVISE_CLIENT_TOKEN,
    SUPPORT_CLIENT_TOKEN,
    INVENTORY_CLIENT_TOKEN,
    USER_CLIENT_TOKEN,
  ],
})
export class DownstreamClientsModule {}
