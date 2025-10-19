import {
  Controller,
  Get,
  Query,
  Headers,
  HttpCode,
  HttpStatus,
  UseGuards,
  Logger,
} from '@nestjs/common';
import { ApiTags, ApiOperation, ApiResponse, ApiQuery, ApiHeader } from '@nestjs/swagger';
import { JwtAuthGuard } from '../auth/guards/jwt-auth.guard';
import { CommonService } from './common.service';
import { PrefetchResponseDto } from './dto/prefetch.dto';

@ApiTags('Common')
@Controller('api/v1/common')
export class CommonController {
  private readonly logger = new Logger(CommonController.name);

  constructor(private readonly commonService: CommonService) {}

  @Get('prefetch')
  @HttpCode(HttpStatus.ACCEPTED)
  @ApiOperation({
    summary: 'Prefetch critical data for page rendering optimization',
    description: 'Aggregates data from multiple services for faster page loads',
  })
  @ApiQuery({
    name: 'route',
    required: true,
    description: 'Target route for prefetch optimization',
    example: '/customer/home',
  })
  @ApiQuery({
    name: 'persona',
    required: true,
    description: 'User persona (customer|admin)',
    enum: ['customer', 'admin'],
  })
  @ApiHeader({
    name: 'Authorization',
    required: false,
    description: 'JWT token (optional for public routes)',
  })
  @ApiResponse({
    status: 202,
    description: 'Prefetch request accepted',
    type: PrefetchResponseDto,
  })
  @ApiResponse({
    status: 400,
    description: 'Invalid route or persona',
  })
  async prefetch(
    @Query('route') route: string,
    @Query('persona') persona: 'customer' | 'admin',
    @Headers('authorization') authorization?: string,
  ): Promise<PrefetchResponseDto> {
    this.logger.log(`Prefetch requested for route: ${route}, persona: ${persona}`);

    const traceId = await this.commonService.initiatePrefetch(
      route,
      persona,
      authorization,
    );

    return {
      status: 'accepted',
      traceId,
      route,
      persona,
      estimatedCompletionMs: 500,
    };
  }


}