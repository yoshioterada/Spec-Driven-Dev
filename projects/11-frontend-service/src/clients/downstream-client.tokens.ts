export const AUTHENTICATION_CLIENT_TOKEN: symbol = Symbol('IAuthenticationClient');
export const SALES_CLIENT_TOKEN: symbol = Symbol('ISalesClient');
export const LOYALTY_CLIENT_TOKEN: symbol = Symbol('ILoyaltyClient');
export const COUPON_CLIENT_TOKEN: symbol = Symbol('ICouponClient');
export const AI_ADVISE_CLIENT_TOKEN: symbol = Symbol('IAIAdviseClient');
export const SUPPORT_CLIENT_TOKEN: symbol = Symbol('ISupportClient');
export const INVENTORY_CLIENT_TOKEN: symbol = Symbol('IInventoryClient');
export const USER_CLIENT_TOKEN: symbol = Symbol('IUserClient');
export const CATALOG_CLIENT_TOKEN: symbol = Symbol('ICatalogClient');
export const PAYMENT_CLIENT_TOKEN: symbol = Symbol('IPaymentClient');
export const RESILIENCE_SERVICE_TOKEN: symbol = Symbol('IResilienceService');

// Export grouped tokens for easy access
export const DOWNSTREAM_CLIENT_TOKENS = {
  AUTHENTICATION: AUTHENTICATION_CLIENT_TOKEN,
  SALES: SALES_CLIENT_TOKEN,
  LOYALTY: LOYALTY_CLIENT_TOKEN,
  COUPON: COUPON_CLIENT_TOKEN,
  AI_ADVISE: AI_ADVISE_CLIENT_TOKEN,
  SUPPORT: SUPPORT_CLIENT_TOKEN,
  INVENTORY: INVENTORY_CLIENT_TOKEN,
  USER: USER_CLIENT_TOKEN,
  CATALOG: CATALOG_CLIENT_TOKEN,
  PAYMENT: PAYMENT_CLIENT_TOKEN,
} as const;
