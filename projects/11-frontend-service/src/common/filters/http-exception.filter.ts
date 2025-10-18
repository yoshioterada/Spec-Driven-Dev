import {
  ExceptionFilter,
  Catch,
  ArgumentsHost,
  HttpException,
  HttpStatus,
} from '@nestjs/common';
import { FastifyReply } from 'fastify';

/**
 * Global exception filter that transforms exceptions to RFC7807 Problem+JSON format
 * as specified in Section 4 of the design document.
 */
@Catch()
export class HttpExceptionFilter implements ExceptionFilter {
  catch(exception: unknown, host: ArgumentsHost) {
    const ctx = host.switchToHttp();
    const response = ctx.getResponse<FastifyReply>();
    const request = ctx.getRequest();

    let status = HttpStatus.INTERNAL_SERVER_ERROR;
    let message = 'Internal server error';
    let type = 'https://ski-shop.example.com/problems/internal-error';
    let title = 'Internal Server Error';
    let detail = message;

    if (exception instanceof HttpException) {
      status = exception.getStatus();
      const exceptionResponse = exception.getResponse();
      
      if (typeof exceptionResponse === 'object' && exceptionResponse !== null) {
        const responseObj = exceptionResponse as any;
        message = responseObj.message || exception.message;
        detail = Array.isArray(message) ? message.join(', ') : message;
      } else {
        detail = String(exceptionResponse);
      }

      // Map common HTTP status codes to appropriate titles
      switch (status) {
        case HttpStatus.BAD_REQUEST:
          type = 'https://ski-shop.example.com/problems/bad-request';
          title = 'Bad Request';
          break;
        case HttpStatus.UNAUTHORIZED:
          type = 'https://ski-shop.example.com/problems/unauthorized';
          title = 'Unauthorized';
          break;
        case HttpStatus.FORBIDDEN:
          type = 'https://ski-shop.example.com/problems/forbidden';
          title = 'Forbidden';
          break;
        case HttpStatus.NOT_FOUND:
          type = 'https://ski-shop.example.com/problems/not-found';
          title = 'Not Found';
          break;
        case HttpStatus.CONFLICT:
          type = 'https://ski-shop.example.com/problems/conflict';
          title = 'Conflict';
          break;
        case HttpStatus.TOO_MANY_REQUESTS:
          type = 'https://ski-shop.example.com/problems/too-many-requests';
          title = 'Too Many Requests';
          break;
        case HttpStatus.GATEWAY_TIMEOUT:
          type = 'https://ski-shop.example.com/problems/upstream-timeout';
          title = 'Gateway Timeout';
          break;
      }
    }

    // RFC7807 Problem+JSON response format
    const problemJson = {
      type,
      title,
      status,
      detail,
      instance: request.url,
      traceId: request.headers['x-trace-id'] || request.id || 'unknown',
    };

    response.status(status).header('Content-Type', 'application/problem+json').send(problemJson);
  }
}
