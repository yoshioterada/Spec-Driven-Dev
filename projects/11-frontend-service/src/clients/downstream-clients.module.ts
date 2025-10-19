import { Module } from '@nestjs/common';
import { HttpModule } from '@nestjs/axios';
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
import { UserManagementClient } from './user-management.client';
import { CatalogServiceClient } from './catalog.client';
import { InventoryManagementClient } from './inventory-management.client';
import { PaymentClient } from './payment.client';
import { SalesClient } from './sales-management.client';
import { AuthenticationClient } from './authentication.client';
import { ResilienceModule } from '../resilience/resilience.module';
import { ResilienceService } from '../services/resilience.service';
import {
  AUTHENTICATION_CLIENT_TOKEN,
  SALES_CLIENT_TOKEN,
  LOYALTY_CLIENT_TOKEN,
  COUPON_CLIENT_TOKEN,
  AI_ADVISE_CLIENT_TOKEN,
  SUPPORT_CLIENT_TOKEN,
  INVENTORY_CLIENT_TOKEN,
  USER_CLIENT_TOKEN,
  CATALOG_CLIENT_TOKEN,
  PAYMENT_CLIENT_TOKEN,
  RESILIENCE_SERVICE_TOKEN,
} from './downstream-client.tokens';

/**
 * Downstream Clients Module
 * Provides access to all downstream microservice clients
 * Currently using mock implementations; swap with HTTP clients when services are deployed
 */
@Module({
  imports: [
    HttpModule.register({
      timeout: 5000,
      maxRedirects: 5,
    }),
    ResilienceModule,
  ],
  providers: [
    // Resilience service
    { provide: RESILIENCE_SERVICE_TOKEN, useClass: ResilienceService },
    
    // Real HTTP client implementations
    { provide: USER_CLIENT_TOKEN, useClass: UserManagementClient },
    { provide: CATALOG_CLIENT_TOKEN, useClass: CatalogServiceClient },
    { provide: INVENTORY_CLIENT_TOKEN, useClass: InventoryManagementClient },
    { provide: PAYMENT_CLIENT_TOKEN, useClass: PaymentClient },
    { provide: SALES_CLIENT_TOKEN, useClass: SalesClient },
    { provide: AUTHENTICATION_CLIENT_TOKEN, useClass: AuthenticationClient },
    
    // Mock implementations (ready to be swapped with real HTTP clients)
    // (Keeping these as fallbacks during development)
    { provide: LOYALTY_CLIENT_TOKEN, useClass: MockLoyaltyClient },
    { provide: COUPON_CLIENT_TOKEN, useClass: MockCouponClient },
    { provide: AI_ADVISE_CLIENT_TOKEN, useClass: MockAIAdviseClient },
    { provide: SUPPORT_CLIENT_TOKEN, useClass: MockSupportClient },
  ],
  exports: [
    RESILIENCE_SERVICE_TOKEN,
    AUTHENTICATION_CLIENT_TOKEN,
    SALES_CLIENT_TOKEN,
    LOYALTY_CLIENT_TOKEN,
    COUPON_CLIENT_TOKEN,
    AI_ADVISE_CLIENT_TOKEN,
    SUPPORT_CLIENT_TOKEN,
    INVENTORY_CLIENT_TOKEN,
    USER_CLIENT_TOKEN,
    CATALOG_CLIENT_TOKEN,
    PAYMENT_CLIENT_TOKEN,
  ],
})
export class DownstreamClientsModule {}
