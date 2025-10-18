import { Injectable, OnModuleInit } from '@nestjs/common';
import { Registry, Counter, Histogram, Gauge } from 'prom-client';

/**
 * Metrics Service for Prometheus-compatible metrics
 * Implements observability as specified in Section 9 of the design document
 */
@Injectable()
export class MetricsService implements OnModuleInit {
  private readonly registry: Registry;

  // Cache metrics
  private readonly cacheHitCounter: Counter;
  private readonly cacheMissCounter: Counter;
  private readonly cacheLatencyHistogram: Histogram;

  // SSE metrics
  private readonly sseActiveConnectionsGauge: Gauge;
  private readonly sseConnectionsCounter: Counter;
  private readonly sseDisconnectionsCounter: Counter;

  // API metrics
  private readonly httpRequestDurationHistogram: Histogram;
  private readonly httpRequestCounter: Counter;

  // Badge metrics
  private readonly badgeUpdateLagHistogram: Histogram;

  // Outbox metrics
  private readonly outboxBacklogGauge: Gauge;
  private readonly outboxPublishedCounter: Counter;

  constructor() {
    this.registry = new Registry();

    // Cache metrics
    this.cacheHitCounter = new Counter({
      name: 'frontend_cache_hit_total',
      help: 'Total number of cache hits',
      labelNames: ['route', 'persona'],
      registers: [this.registry],
    });

    this.cacheMissCounter = new Counter({
      name: 'frontend_cache_miss_total',
      help: 'Total number of cache misses',
      labelNames: ['route', 'persona'],
      registers: [this.registry],
    });

    this.cacheLatencyHistogram = new Histogram({
      name: 'frontend_cache_operation_duration_seconds',
      help: 'Cache operation duration in seconds',
      labelNames: ['operation'],
      buckets: [0.001, 0.005, 0.01, 0.025, 0.05, 0.1],
      registers: [this.registry],
    });

    // SSE metrics
    this.sseActiveConnectionsGauge = new Gauge({
      name: 'frontend_sse_active_connections',
      help: 'Number of active SSE connections',
      registers: [this.registry],
    });

    this.sseConnectionsCounter = new Counter({
      name: 'frontend_sse_connections_total',
      help: 'Total number of SSE connections',
      registers: [this.registry],
    });

    this.sseDisconnectionsCounter = new Counter({
      name: 'frontend_sse_disconnections_total',
      help: 'Total number of SSE disconnections',
      registers: [this.registry],
    });

    // API metrics
    this.httpRequestDurationHistogram = new Histogram({
      name: 'frontend_http_request_duration_seconds',
      help: 'HTTP request duration in seconds',
      labelNames: ['method', 'route', 'status_code'],
      buckets: [0.01, 0.05, 0.1, 0.3, 0.5, 1, 2, 5],
      registers: [this.registry],
    });

    this.httpRequestCounter = new Counter({
      name: 'frontend_http_requests_total',
      help: 'Total number of HTTP requests',
      labelNames: ['method', 'route', 'status_code'],
      registers: [this.registry],
    });

    // Badge metrics
    this.badgeUpdateLagHistogram = new Histogram({
      name: 'frontend_badge_update_lag_seconds',
      help: 'Time between event and badge update in seconds',
      buckets: [0.1, 0.5, 1, 2, 5, 10],
      registers: [this.registry],
    });

    // Outbox metrics
    this.outboxBacklogGauge = new Gauge({
      name: 'frontend_outbox_backlog',
      help: 'Number of unpublished events in outbox',
      registers: [this.registry],
    });

    this.outboxPublishedCounter = new Counter({
      name: 'frontend_outbox_published_total',
      help: 'Total number of published outbox events',
      labelNames: ['event_type'],
      registers: [this.registry],
    });
  }

  onModuleInit() {
    // Register default metrics (CPU, memory, etc.)
    this.registry.setDefaultLabels({
      service: 'frontend-bff',
    });
  }

  // Cache metrics methods
  recordCacheHit(route: string, persona: string): void {
    this.cacheHitCounter.inc({ route, persona });
  }

  recordCacheMiss(route: string, persona: string): void {
    this.cacheMissCounter.inc({ route, persona });
  }

  recordCacheOperation(operation: string, durationMs: number): void {
    this.cacheLatencyHistogram.observe({ operation }, durationMs / 1000);
  }

  // SSE metrics methods
  incrementSseConnections(): void {
    this.sseConnectionsCounter.inc();
    this.sseActiveConnectionsGauge.inc();
  }

  decrementSseConnections(): void {
    this.sseDisconnectionsCounter.inc();
    this.sseActiveConnectionsGauge.dec();
  }

  setSseActiveConnections(count: number): void {
    this.sseActiveConnectionsGauge.set(count);
  }

  // API metrics methods
  recordHttpRequest(method: string, route: string, statusCode: number, durationMs: number): void {
    const labels = {
      method,
      route,
      status_code: statusCode.toString(),
    };
    this.httpRequestDurationHistogram.observe(labels, durationMs / 1000);
    this.httpRequestCounter.inc(labels);
  }

  // Badge metrics methods
  recordBadgeUpdateLag(lagMs: number): void {
    this.badgeUpdateLagHistogram.observe(lagMs / 1000);
  }

  // Outbox metrics methods
  setOutboxBacklog(count: number): void {
    this.outboxBacklogGauge.set(count);
  }

  incrementOutboxPublished(eventType: string): void {
    this.outboxPublishedCounter.inc({ event_type: eventType });
  }

  // Get metrics for Prometheus scraping
  async getMetrics(): Promise<string> {
    return this.registry.metrics();
  }

  getRegistry(): Registry {
    return this.registry;
  }
}
