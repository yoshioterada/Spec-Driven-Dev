import { Injectable, Logger } from '@nestjs/common';
import { Redis } from 'ioredis';
import { Inject } from '@nestjs/common';

export interface SystemMetrics {
  memory: {
    heapUsed: number;
    heapTotal: number;
    heapUtilization: number;
    rss: number;
    external: number;
    arrayBuffers: number;
  };
  process: {
    uptime: number;
    pid: number;
    version: string;
    platform: string;
    arch: string;
  };
  eventLoop: {
    lagMs: number;
  };
  gc?: {
    totalGCTime: number;
    totalGCRuns: number;
  };
}

export interface BusinessMetrics {
  requests: {
    total: number;
    successful: number;
    failed: number;
    errorRate: number;
  };
  endpoints: {
    [key: string]: {
      totalRequests: number;
      averageResponseTime: number;
      errorRate: number;
    };
  };
  cache: {
    hits: number;
    misses: number;
    hitRate: number;
  };
  circuitBreaker: {
    [serviceName: string]: {
      state: 'CLOSED' | 'OPEN' | 'HALF_OPEN';
      failureCount: number;
      successCount: number;
      lastFailureTime?: string;
    };
  };
}

/**
 * Metrics Service
 * Collects and formats application metrics for monitoring systems
 */
@Injectable()
export class MetricsService {
  private readonly logger = new Logger(MetricsService.name);
  private startTime = Date.now();
  private metrics = new Map<string, any>();

  constructor(
    @Inject('REDIS_CLIENT') private readonly redis: Redis,
  ) {}

  /**
   * Get Prometheus-formatted metrics
   */
  async getPrometheusMetrics(): Promise<string> {
    const systemMetrics = await this.getSystemMetrics();
    const businessMetrics = await this.getBusinessMetrics();

    let output = '';

    // System metrics
    output += `# HELP nodejs_memory_heap_used_bytes Process heap memory used\n`;
    output += `# TYPE nodejs_memory_heap_used_bytes gauge\n`;
    output += `nodejs_memory_heap_used_bytes ${systemMetrics.memory.heapUsed}\n\n`;

    output += `# HELP nodejs_memory_heap_total_bytes Process heap memory total\n`;
    output += `# TYPE nodejs_memory_heap_total_bytes gauge\n`;
    output += `nodejs_memory_heap_total_bytes ${systemMetrics.memory.heapTotal}\n\n`;

    output += `# HELP nodejs_memory_heap_utilization_ratio Process heap memory utilization\n`;
    output += `# TYPE nodejs_memory_heap_utilization_ratio gauge\n`;
    output += `nodejs_memory_heap_utilization_ratio ${systemMetrics.memory.heapUtilization}\n\n`;

    output += `# HELP process_uptime_seconds Process uptime in seconds\n`;
    output += `# TYPE process_uptime_seconds gauge\n`;
    output += `process_uptime_seconds ${systemMetrics.process.uptime}\n\n`;

    output += `# HELP nodejs_eventloop_lag_seconds Event loop lag in seconds\n`;
    output += `# TYPE nodejs_eventloop_lag_seconds gauge\n`;
    output += `nodejs_eventloop_lag_seconds ${systemMetrics.eventLoop.lagMs / 1000}\n\n`;

    // Business metrics
    output += `# HELP http_requests_total Total number of HTTP requests\n`;
    output += `# TYPE http_requests_total counter\n`;
    output += `http_requests_total ${businessMetrics.requests.total}\n\n`;

    output += `# HELP http_requests_error_rate HTTP request error rate\n`;
    output += `# TYPE http_requests_error_rate gauge\n`;
    output += `http_requests_error_rate ${businessMetrics.requests.errorRate}\n\n`;

    output += `# HELP cache_hit_rate Cache hit rate\n`;
    output += `# TYPE cache_hit_rate gauge\n`;
    output += `cache_hit_rate ${businessMetrics.cache.hitRate}\n\n`;

    // Circuit breaker metrics
    for (const [service, cbMetrics] of Object.entries(businessMetrics.circuitBreaker)) {
      output += `# HELP circuit_breaker_state Circuit breaker state (0=CLOSED, 1=OPEN, 2=HALF_OPEN)\n`;
      output += `# TYPE circuit_breaker_state gauge\n`;
      const stateValue = cbMetrics.state === 'CLOSED' ? 0 : cbMetrics.state === 'OPEN' ? 1 : 2;
      output += `circuit_breaker_state{service="${service}"} ${stateValue}\n\n`;

      output += `# HELP circuit_breaker_failure_count Circuit breaker failure count\n`;
      output += `# TYPE circuit_breaker_failure_count counter\n`;
      output += `circuit_breaker_failure_count{service="${service}"} ${cbMetrics.failureCount}\n\n`;
    }

    return output;
  }

  /**
   * Get system-level metrics
   */
  async getSystemMetrics(): Promise<SystemMetrics> {
    const memoryUsage = process.memoryUsage();
    const eventLoopLag = await this.measureEventLoopLag();

    return {
      memory: {
        heapUsed: memoryUsage.heapUsed,
        heapTotal: memoryUsage.heapTotal,
        heapUtilization: memoryUsage.heapUsed / memoryUsage.heapTotal,
        rss: memoryUsage.rss,
        external: memoryUsage.external,
        arrayBuffers: memoryUsage.arrayBuffers,
      },
      process: {
        uptime: process.uptime(),
        pid: process.pid,
        version: process.version,
        platform: process.platform,
        arch: process.arch,
      },
      eventLoop: {
        lagMs: eventLoopLag,
      },
    };
  }

  /**
   * Get business-specific metrics
   */
  async getBusinessMetrics(): Promise<BusinessMetrics> {
    try {
      // Get metrics from Redis
      const cacheStats = await this.getCacheStats();
      const circuitBreakerStats = await this.getCircuitBreakerStats();
      const requestStats = await this.getRequestStats();

      return {
        requests: requestStats,
        endpoints: await this.getEndpointStats(),
        cache: cacheStats,
        circuitBreaker: circuitBreakerStats,
      };
    } catch (error) {
      this.logger.error('Failed to get business metrics', { error: error.message });
      return {
        requests: { total: 0, successful: 0, failed: 0, errorRate: 0 },
        endpoints: {},
        cache: { hits: 0, misses: 0, hitRate: 0 },
        circuitBreaker: {},
      };
    }
  }

  private async measureEventLoopLag(): Promise<number> {
    return new Promise((resolve) => {
      const start = process.hrtime.bigint();
      setImmediate(() => {
        const lag = Number(process.hrtime.bigint() - start) / 1000000; // Convert to ms
        resolve(lag);
      });
    });
  }

  private async getCacheStats(): Promise<{ hits: number; misses: number; hitRate: number }> {
    try {
      const hits = await this.redis.get('metrics:cache:hits') || '0';
      const misses = await this.redis.get('metrics:cache:misses') || '0';
      const hitsNum = parseInt(hits, 10);
      const missesNum = parseInt(misses, 10);
      const total = hitsNum + missesNum;
      
      return {
        hits: hitsNum,
        misses: missesNum,
        hitRate: total > 0 ? hitsNum / total : 0,
      };
    } catch (error) {
      this.logger.error('Failed to get cache stats', { error: error.message });
      return { hits: 0, misses: 0, hitRate: 0 };
    }
  }

  private async getCircuitBreakerStats(): Promise<BusinessMetrics['circuitBreaker']> {
    try {
      const keys = await this.redis.keys('metrics:circuit_breaker:*');
      const stats: BusinessMetrics['circuitBreaker'] = {};

      for (const key of keys) {
        const serviceName = key.split(':')[2];
        const data = await this.redis.get(key);
        
        if (data) {
          stats[serviceName] = JSON.parse(data);
        }
      }

      return stats;
    } catch (error) {
      this.logger.error('Failed to get circuit breaker stats', { error: error.message });
      return {};
    }
  }

  private async getRequestStats(): Promise<BusinessMetrics['requests']> {
    try {
      const total = await this.redis.get('metrics:requests:total') || '0';
      const successful = await this.redis.get('metrics:requests:successful') || '0';
      const failed = await this.redis.get('metrics:requests:failed') || '0';
      
      const totalNum = parseInt(total, 10);
      const successfulNum = parseInt(successful, 10);
      const failedNum = parseInt(failed, 10);

      return {
        total: totalNum,
        successful: successfulNum,
        failed: failedNum,
        errorRate: totalNum > 0 ? failedNum / totalNum : 0,
      };
    } catch (error) {
      this.logger.error('Failed to get request stats', { error: error.message });
      return { total: 0, successful: 0, failed: 0, errorRate: 0 };
    }
  }

  private async getEndpointStats(): Promise<BusinessMetrics['endpoints']> {
    try {
      const keys = await this.redis.keys('metrics:endpoint:*');
      const stats: BusinessMetrics['endpoints'] = {};

      for (const key of keys) {
        const endpoint = key.replace('metrics:endpoint:', '');
        const data = await this.redis.get(key);
        
        if (data) {
          stats[endpoint] = JSON.parse(data);
        }
      }

      return stats;
    } catch (error) {
      this.logger.error('Failed to get endpoint stats', { error: error.message });
      return {};
    }
  }

  /**
   * Increment cache hit counter
   */
  async incrementCacheHits(): Promise<void> {
    try {
      await this.redis.incr('metrics:cache:hits');
    } catch (error) {
      this.logger.error('Failed to increment cache hits', { error: error.message });
    }
  }

  /**
   * Increment cache miss counter
   */
  async incrementCacheMisses(): Promise<void> {
    try {
      await this.redis.incr('metrics:cache:misses');
    } catch (error) {
      this.logger.error('Failed to increment cache misses', { error: error.message });
    }
  }

  /**
   * Update circuit breaker metrics
   */
  async updateCircuitBreakerMetrics(
    service: string,
    state: 'CLOSED' | 'OPEN' | 'HALF_OPEN',
    failureCount: number,
    successCount: number,
    lastFailureTime?: Date
  ): Promise<void> {
    try {
      const metrics = {
        state,
        failureCount,
        successCount,
        lastFailureTime: lastFailureTime?.toISOString(),
      };

      await this.redis.setex(
        `metrics:circuit_breaker:${service}`,
        3600, // 1 hour TTL
        JSON.stringify(metrics)
      );
    } catch (error) {
      this.logger.error('Failed to update circuit breaker metrics', { 
        service, 
        error: error.message 
      });
    }
  }

  /**
   * Update endpoint metrics
   */
  async updateEndpointMetrics(
    endpoint: string,
    responseTime: number,
    isError: boolean
  ): Promise<void> {
    try {
      const key = `metrics:endpoint:${endpoint}`;
      const existing = await this.redis.get(key);
      
      let stats = {
        totalRequests: 0,
        totalResponseTime: 0,
        errorCount: 0,
        averageResponseTime: 0,
        errorRate: 0,
      };

      if (existing) {
        stats = JSON.parse(existing);
      }

      stats.totalRequests++;
      stats.totalResponseTime += responseTime;
      
      if (isError) {
        stats.errorCount++;
        await this.redis.incr('metrics:requests:failed');
      } else {
        await this.redis.incr('metrics:requests:successful');
      }

      await this.redis.incr('metrics:requests:total');

      stats.averageResponseTime = stats.totalResponseTime / stats.totalRequests;
      stats.errorRate = stats.errorCount / stats.totalRequests;

      await this.redis.setex(key, 3600, JSON.stringify(stats));
    } catch (error) {
      this.logger.error('Failed to update endpoint metrics', { 
        endpoint, 
        error: error.message 
      });
    }
  }

  /**
   * Reset all metrics
   */
  async resetMetrics(): Promise<void> {
    try {
      const keys = await this.redis.keys('metrics:*');
      if (keys.length > 0) {
        await this.redis.del(...keys);
      }
      
      this.metrics.clear();
      this.logger.log('All metrics reset successfully');
    } catch (error) {
      this.logger.error('Failed to reset metrics', { error: error.message });
    }
  }
}