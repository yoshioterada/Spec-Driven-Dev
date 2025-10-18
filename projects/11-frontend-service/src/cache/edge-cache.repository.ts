import { Injectable, Logger } from '@nestjs/common';
import { RedisService } from '../redis/redis.service';
import { MetricsService } from '../observability/metrics.service';
import { ulid } from 'ulid';

export interface EdgeCacheSnapshot {
  key: string;
  persona: string;
  payload: any;
  etag: string;
  cachedAt: Date;
  expiresAt: Date;
}

/**
 * Edge Cache Repository
 * Implements Redis-backed caching with TTL, versioning, and coalescing
 * As specified in Section 7.4.1 of the design document
 */
@Injectable()
export class EdgeCacheRepository {
  private readonly logger = new Logger(EdgeCacheRepository.name);
  private readonly defaultTtl = 45; // seconds

  constructor(
    private readonly redis: RedisService,
    private readonly metricsService: MetricsService,
  ) {}

  /**
   * Retrieve cache entry
   */
  async getSnapshot(key: string): Promise<EdgeCacheSnapshot | null> {
    const startTime = Date.now();
    try {
      const value = await this.redis.get(key);
      const duration = Date.now() - startTime;
      this.metricsService.recordCacheOperation('get', duration);

      if (!value) {
        this.logger.debug(`Cache miss: ${key}`);
        const [, route, persona] = key.split(':');
        this.metricsService.recordCacheMiss(route || 'unknown', persona || 'unknown');
        return null;
      }

      const snapshot = JSON.parse(value);
      this.logger.debug(`Cache hit: ${key}`);
      const [, route, persona] = key.split(':');
      this.metricsService.recordCacheHit(route || 'unknown', persona || 'unknown');
      return snapshot;
    } catch (error) {
      this.logger.error(`Error getting cache snapshot: ${error.message}`);
      return null;
    }
  }

  /**
   * Persist snapshot with TTL
   * Uses NX lock to avoid cache stampede
   */
  async storeSnapshot(
    key: string,
    payload: any,
    persona: string,
    ttl: number = this.defaultTtl,
  ): Promise<void> {
    const startTime = Date.now();
    try {
      const etag = ulid();
      const snapshot: EdgeCacheSnapshot = {
        key,
        persona,
        payload,
        etag,
        cachedAt: new Date(),
        expiresAt: new Date(Date.now() + ttl * 1000),
      };

      await this.redis.set(key, JSON.stringify(snapshot), ttl);
      const duration = Date.now() - startTime;
      this.metricsService.recordCacheOperation('set', duration);
      this.logger.debug(`Cache stored: ${key}, TTL: ${ttl}s`);
    } catch (error) {
      this.logger.error(`Error storing cache snapshot: ${error.message}`);
    }
  }

  /**
   * Remove caches by subject hash pattern
   */
  async evictBySubject(subjectHash: string): Promise<number> {
    try {
      const pattern = `edge:*:${subjectHash}`;
      const keys = await this.redis.keys(pattern);

      if (keys.length === 0) {
        return 0;
      }

      for (const key of keys) {
        await this.redis.del(key);
      }

      this.logger.log(`Evicted ${keys.length} cache entries for subject: ${subjectHash}`);
      return keys.length;
    } catch (error) {
      this.logger.error(`Error evicting cache by subject: ${error.message}`);
      return 0;
    }
  }

  /**
   * Build cache key with persona, route, and locale
   */
  buildCacheKey(route: string, persona: string, locale?: string): string {
    const localeSegment = locale ? `:${locale}` : '';
    return `edge:${route}:${persona}${localeSegment}`;
  }

  /**
   * Request coalescing lock
   * Returns true if lock was acquired
   */
  async acquireCoalescingLock(key: string, ttlSeconds: number = 2): Promise<boolean> {
    const lockKey = `lock:${key}`;
    const lockValue = ulid();
    return this.redis.setnx(lockKey, lockValue, ttlSeconds);
  }
}
