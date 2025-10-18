import { Controller, Sse, MessageEvent, Query } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiResponse, ApiQuery } from '@nestjs/swagger';
import { Observable } from 'rxjs';
import { SseGateway } from './sse.gateway';
import { CurrentUser, UserPayload } from '../auth/decorators/current-user.decorator';

/**
 * Server-Sent Events Controller
 * Provides real-time updates via SSE stream
 * As specified in Section 6.3 of the design document
 */
@ApiTags('sse')
@Controller('api/v1/common')
export class SseController {
  constructor(private readonly sseGateway: SseGateway) {}

  @Sse('sse')
  @ApiOperation({ summary: 'Subscribe to Server-Sent Events stream for real-time updates' })
  @ApiResponse({ status: 200, description: 'SSE stream established' })
  @ApiQuery({ name: 'channel', required: false, description: 'Specific channel to subscribe to' })
  stream(
    @CurrentUser() user: UserPayload,
    @Query('channel') channel?: string,
  ): Observable<MessageEvent> {
    return this.sseGateway.subscribe(user.userId, channel);
  }
}
