import { Injectable, Logger } from '@nestjs/common';

export enum FeatureFlag {
  // Edge caching features
  FEAT_FRONTEND_EDGE_REVALIDATE = 'FEAT_FRONTEND_EDGE_REVALIDATE',
  
  // Safety toggles
  SAFE_FRONTEND_BYPASS_CACHE = 'SAFE_FRONTEND_BYPASS_CACHE',
  SAFE_FRONTEND_SESSION_STRICT = 'SAFE_FRONTEND_SESSION_STRICT',
  
  // Recommendation features
  FEAT_RECO_PERSONALIZED = 'FEAT_RECO_PERSONALIZED',
  
  // Admin features
  FEAT_ADMIN_DUAL_APPROVAL = 'FEAT_ADMIN_DUAL_APPROVAL',
}

export interface FlagEvaluation {
  enabled: boolean;
  variant?: string;
  metadata?: Record<string, any>;
}

/**
 * Feature Flags Service
 * Implements feature flag evaluation as specified in Section 11 of the design document
 * 
 * In production, this would integrate with Azure App Configuration
 * For now, uses environment variables and defaults
 */
@Injectable()
export class FeatureFlagsService {
  private readonly logger = new Logger(FeatureFlagsService.name);
  private readonly flagCache = new Map<string, FlagEvaluation>();
  private readonly cacheTTL = 60000; // 60 seconds

  constructor() {
    this.loadFlagsFromEnv();
  }

  /**
   * Evaluate a feature flag for a given context
   */
  evaluate(
    flag: FeatureFlag,
    context?: {
      userId?: string;
      persona?: string;
      locale?: string;
    },
  ): FlagEvaluation {
    const cached = this.flagCache.get(flag);
    if (cached) {
      return cached;
    }

    // Default flag states (will be replaced by Azure App Configuration)
    const evaluation = this.getDefaultEvaluation(flag, context);
    
    // Cache the result
    this.flagCache.set(flag, evaluation);
    setTimeout(() => this.flagCache.delete(flag), this.cacheTTL);

    this.logger.debug(`Flag ${flag} evaluated: ${evaluation.enabled} for context ${JSON.stringify(context)}`);
    return evaluation;
  }

  /**
   * Check if a flag is enabled
   */
  isEnabled(flag: FeatureFlag, context?: any): boolean {
    return this.evaluate(flag, context).enabled;
  }

  /**
   * Get all flag states (for admin dashboard)
   */
  getAllFlags(): Record<string, FlagEvaluation> {
    const flags: Record<string, FlagEvaluation> = {};
    
    for (const flag of Object.values(FeatureFlag)) {
      flags[flag] = this.evaluate(flag as FeatureFlag);
    }
    
    return flags;
  }

  /**
   * Invalidate cache for a specific flag
   */
  invalidate(flag: FeatureFlag): void {
    this.flagCache.delete(flag);
    this.logger.log(`Flag cache invalidated: ${flag}`);
  }

  /**
   * Invalidate all flag caches
   */
  invalidateAll(): void {
    this.flagCache.clear();
    this.logger.log('All flag caches invalidated');
  }

  private loadFlagsFromEnv(): void {
    // Load initial flag states from environment variables
    // Format: FEATURE_FLAG_<NAME>=true/false
    const envPrefix = 'FEATURE_FLAG_';
    
    for (const [key, value] of Object.entries(process.env)) {
      if (key.startsWith(envPrefix)) {
        const flagName = key.substring(envPrefix.length);
        const enabled = value === 'true';
        
        this.flagCache.set(flagName, {
          enabled,
          metadata: { source: 'environment' },
        });
        
        this.logger.log(`Loaded flag from env: ${flagName} = ${enabled}`);
      }
    }
  }

  private getDefaultEvaluation(
    flag: FeatureFlag,
    context?: any,
  ): FlagEvaluation {
    // Default flag states based on design document
    const defaults: Record<FeatureFlag, FlagEvaluation> = {
      [FeatureFlag.FEAT_FRONTEND_EDGE_REVALIDATE]: {
        enabled: true,
        metadata: { description: 'Enable edge cache revalidation' },
      },
      [FeatureFlag.SAFE_FRONTEND_BYPASS_CACHE]: {
        enabled: false,
        metadata: { description: 'Emergency cache bypass toggle' },
      },
      [FeatureFlag.SAFE_FRONTEND_SESSION_STRICT]: {
        enabled: true,
        metadata: { description: 'Strict session validation' },
      },
      [FeatureFlag.FEAT_RECO_PERSONALIZED]: {
        enabled: false, // Gradual rollout
        metadata: { description: 'Personalized recommendations' },
      },
      [FeatureFlag.FEAT_ADMIN_DUAL_APPROVAL]: {
        enabled: false, // Not yet implemented
        metadata: { description: 'Require dual approval for critical admin actions' },
      },
    };

    return defaults[flag] || { enabled: false };
  }
}
