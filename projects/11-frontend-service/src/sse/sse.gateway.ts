import { Injectable, Logger } from '@nestjs/common';
import { Observable, Subject, interval } from 'rxjs';
import { map, filter } from 'rxjs/operators';
import { MetricsService } from '../observability/metrics.service';

interface SseMessage {
  userId: string;
  channel: string;
  data: any;
  timestamp: Date;
}

/**
 * SSE Gateway
 * Manages SSE connections and message broadcasting
 * As specified in Section 7.3.1 of the design document
 */
@Injectable()
export class SseGateway {
  private readonly logger = new Logger(SseGateway.name);
  private readonly messageSubject = new Subject<SseMessage>();
  private readonly activeConnections = new Map<string, number>();
  private readonly maxConnectionsPerUser = 5;

  constructor(private readonly metricsService: MetricsService) {}

  /**
   * Subscribe to SSE stream
   */
  subscribe(userId: string, channel?: string): Observable<any> {
    // Track connections per user
    const currentConnections = this.activeConnections.get(userId) || 0;
    if (currentConnections >= this.maxConnectionsPerUser) {
      this.logger.warn(`User ${userId} exceeded max SSE connections (${this.maxConnectionsPerUser})`);
      // Return error observable
      return new Observable((observer) => {
        observer.error({ statusCode: 429, message: 'Too many connections' });
      });
    }

    this.activeConnections.set(userId, currentConnections + 1);
    this.metricsService.incrementSseConnections();
    this.logger.log(`SSE connection established for user ${userId}, channel: ${channel || 'all'}`);

    // Heartbeat every 30 seconds
    const heartbeat$ = interval(30000).pipe(
      map(() => ({
        data: { type: 'heartbeat', timestamp: new Date().toISOString() },
      })),
    );

    // User-specific messages
    const userMessages$ = this.messageSubject.pipe(
      filter((msg) => msg.userId === userId && (!channel || msg.channel === channel)),
      map((msg) => ({
        data: {
          type: msg.channel,
          payload: msg.data,
          timestamp: msg.timestamp.toISOString(),
        },
      })),
    );

    // Combine heartbeat and messages
    return new Observable((observer) => {
      const heartbeatSub = heartbeat$.subscribe(observer);
      const messagesSub = userMessages$.subscribe(observer);

      // Cleanup on disconnect
      return () => {
        heartbeatSub.unsubscribe();
        messagesSub.unsubscribe();
        const connections = this.activeConnections.get(userId) || 1;
        this.activeConnections.set(userId, connections - 1);
        this.metricsService.decrementSseConnections();
        this.logger.log(`SSE connection closed for user ${userId}`);
      };
    });
  }

  /**
   * Broadcast message to specific user
   */
  sendToUser(userId: string, channel: string, data: any): void {
    this.messageSubject.next({
      userId,
      channel,
      data,
      timestamp: new Date(),
    });
  }

  /**
   * Broadcast badge update
   */
  broadcastBadgeUpdate(userId: string, badges: any): void {
    this.sendToUser(userId, 'badge-update', badges);
  }

  /**
   * Broadcast notification
   */
  broadcastNotification(userId: string, notification: any): void {
    this.sendToUser(userId, 'notification', notification);
  }

  /**
   * Broadcast to all admin users
   */
  broadcastToAdmins(channel: string, data: any): void {
    // In a real implementation, you'd maintain a list of admin user IDs
    // For now, we'll use a special admin broadcast channel
    this.logger.log(`Broadcasting to admins: ${channel}`);
    
    // This would be implemented with admin user tracking
    // For now, just log the admin message
    this.logger.debug(`Admin broadcast - Channel: ${channel}, Data:`, data);
  }

  /**
   * Broadcast to all connected users
   */
  broadcastToAllUsers(channel: string, data: any): void {
    this.logger.log(`Broadcasting to all users: ${channel}`);
    
    // Get all connected user IDs and send to each
    this.activeConnections.forEach((_, userId) => {
      this.sendToUser(userId, channel, data);
    });
  }

  /**
   * Get active connection count
   */
  getActiveConnections(): number {
    let total = 0;
    this.activeConnections.forEach((count) => {
      total += count;
    });
    return total;
  }

  /**
   * Get connected user count
   */
  getConnectedUserCount(): number {
    return this.activeConnections.size;
  }
}
