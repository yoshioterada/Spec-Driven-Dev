import { NestFactory } from '@nestjs/core';
import { FastifyAdapter, NestFastifyApplication } from '@nestjs/platform-fastify';
import { AppModule } from './app.module';
import { ValidationPipe } from '@nestjs/common';
import { HttpExceptionFilter } from './common/filters/http-exception.filter';
import { LoggingInterceptor } from './common/interceptors/logging.interceptor';
import { DocumentBuilder, SwaggerModule } from '@nestjs/swagger';
import { initializeTracing } from './observability/tracing';
import { join } from 'path';

// Initialize OpenTelemetry tracing before anything else
const tracingSDK = initializeTracing();

async function bootstrap() {
  const app = await NestFactory.create<NestFastifyApplication>(
    AppModule,
    new FastifyAdapter({
      logger: true,
      trustProxy: true,
    }),
  );

  // Serve static files
  await app.register(require('@fastify/static'), {
    root: join(__dirname, '..', 'public'),
    prefix: '/',
    prefixAvoidTrailingSlash: true,
  });

  // Global pipes
  app.useGlobalPipes(
    new ValidationPipe({
      whitelist: true,
      forbidNonWhitelisted: true,
      transform: true,
    }),
  );

  // Global filters
  app.useGlobalFilters(new HttpExceptionFilter());

  // Global interceptors
  app.useGlobalInterceptors(new LoggingInterceptor());

  // CORS configuration
  app.enableCors({
    origin: process.env.CORS_ORIGIN || '*',
    credentials: true,
  });

  // OpenAPI documentation
  const config = new DocumentBuilder()
    .setTitle('Frontend Service (BFF) API')
    .setDescription('Aggregated APIs for Ski Shop E-commerce Platform')
    .setVersion('0.1.0')
    .addTag('health', 'Health check endpoints')
    .addBearerAuth(
      {
        type: 'http',
        scheme: 'bearer',
        bearerFormat: 'JWT',
        description: 'Azure Entra ID JWT token',
      },
      'azure-entra-jwt',
    )
    .build();

  const document = SwaggerModule.createDocument(app, config);
  SwaggerModule.setup('api-docs', app, document);

  const port = process.env.PORT || 3000;
  await app.listen(port, '0.0.0.0');
  
  console.log(`Frontend BFF is running on: http://localhost:${port}`);
  console.log(`OpenAPI documentation: http://localhost:${port}/api-docs`);
  console.log(`Metrics endpoint: http://localhost:${port}/metrics`);

  // Graceful shutdown
  process.on('SIGTERM', async () => {
    console.log('SIGTERM received, shutting down gracefully');
    await app.close();
    if (tracingSDK) {
      const { shutdownTracing } = await import('./observability/tracing');
      await shutdownTracing(tracingSDK);
    }
    process.exit(0);
  });
}

bootstrap();
