import { Injectable, Logger } from '@nestjs/common';
import { MetricsService } from '../observability/metrics.service';
import * as crypto from 'crypto';

export interface OutboxEvent {
  id: string;
  eventType: string;
  payload: any;
  occurredAt: Date;
  published: boolean;
  publishedAt?: Date;
  retryCount: number;
  signature?: string;
}

/**
 * Outbox Service
 * Implements transactional outbox pattern as specified in Section 6 of the design document
 * 
 * In production, this would use a PostgreSQL outbox table with batch processing
 * For now, uses in-memory storage for demonstration
 */
@Injectable()
export class OutboxService {
  private readonly logger = new Logger(OutboxService.name);
  private readonly events: Map<string, OutboxEvent> = new Map();
  private readonly signingKey = process.env.EVENT_SIGNING_KEY || 'dev-key-change-in-production';

  constructor(private readonly metricsService: MetricsService) {
    // Start background processor
    this.startProcessor();
  }

  /**
   * Store event in outbox (transactional with business logic)
   */
  async store(eventType: string, payload: any): Promise<void> {
    const event: OutboxEvent = {
      id: this.generateId(),
      eventType,
      payload,
      occurredAt: new Date(),
      published: false,
      retryCount: 0,
    };

    // Sign the event
    event.signature = this.signEvent(event);

    this.events.set(event.id, event);
    this.logger.log(`Event stored in outbox: ${eventType} (${event.id})`);

    // Update metrics
    this.metricsService.setOutboxBacklog(this.getUnpublishedCount());
  }

  /**
   * Publish pending events (batch processing)
   */
  async publishPending(batchSize: number = 10): Promise<number> {
    const unpublished = Array.from(this.events.values())
      .filter(e => !e.published)
      .slice(0, batchSize);

    let published = 0;

    for (const event of unpublished) {
      try {
        await this.publishEvent(event);
        event.published = true;
        event.publishedAt = new Date();
        
        this.metricsService.incrementOutboxPublished(event.eventType);
        published++;
        
        this.logger.log(`Event published: ${event.eventType} (${event.id})`);
      } catch (error) {
        event.retryCount++;
        this.logger.error(`Failed to publish event ${event.id}: ${error.message}`);
        
        // Move to DLQ after max retries
        if (event.retryCount >= 5) {
          this.logger.error(`Event ${event.id} moved to DLQ after ${event.retryCount} retries`);
          this.events.delete(event.id);
        }
      }
    }

    // Update backlog metric
    this.metricsService.setOutboxBacklog(this.getUnpublishedCount());

    return published;
  }

  /**
   * Get unpublished event count
   */
  getUnpublishedCount(): number {
    return Array.from(this.events.values()).filter(e => !e.published).length;
  }

  /**
   * Clear published events older than retention period
   */
  async cleanup(retentionMs: number = 3600000): Promise<number> {
    const cutoff = Date.now() - retentionMs;
    let cleaned = 0;

    for (const [id, event] of this.events.entries()) {
      if (event.published && event.publishedAt && event.publishedAt.getTime() < cutoff) {
        this.events.delete(id);
        cleaned++;
      }
    }

    if (cleaned > 0) {
      this.logger.log(`Cleaned up ${cleaned} published events`);
    }

    return cleaned;
  }

  /**
   * Sign event with HMAC-SHA256
   */
  private signEvent(event: OutboxEvent): string {
    const payload = JSON.stringify({
      id: event.id,
      eventType: event.eventType,
      occurredAt: event.occurredAt.toISOString(),
      payload: event.payload,
    });

    return crypto
      .createHmac('sha256', this.signingKey)
      .update(payload)
      .digest('hex');
  }

  /**
   * Verify event signature
   */
  verifySignature(event: OutboxEvent): boolean {
    if (!event.signature) {
      return false;
    }

    const expectedSignature = this.signEvent(event);
    return crypto.timingSafeEqual(
      Buffer.from(event.signature, 'hex'),
      Buffer.from(expectedSignature, 'hex'),
    );
  }

  /**
   * Publish single event to Service Bus
   */
  private async publishEvent(event: OutboxEvent): Promise<void> {
    // In production, this would publish to Azure Service Bus
    // For now, just simulate the publish
    
    await new Promise(resolve => setTimeout(resolve, 10)); // Simulate network delay
    
    // Placeholder for Azure Service Bus integration
    this.logger.debug(`Publishing to Service Bus: ${event.eventType}`);
  }

  /**
   * Background processor (runs every 5 seconds)
   */
  private startProcessor(): void {
    setInterval(async () => {
      try {
        const published = await this.publishPending(10);
        if (published > 0) {
          this.logger.debug(`Outbox processor published ${published} events`);
        }

        // Cleanup old events
        await this.cleanup();
      } catch (error) {
        this.logger.error(`Outbox processor error: ${error.message}`);
      }
    }, 5000);
  }

  private generateId(): string {
    return `${Date.now()}-${Math.random().toString(36).substring(2, 11)}`;
  }
}
