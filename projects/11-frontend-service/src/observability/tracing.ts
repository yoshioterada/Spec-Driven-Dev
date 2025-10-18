import { NodeSDK } from '@opentelemetry/sdk-node';
import { getNodeAutoInstrumentations } from '@opentelemetry/auto-instrumentations-node';
import { OTLPTraceExporter } from '@opentelemetry/exporter-trace-otlp-http';
import { SEMRESATTRS_SERVICE_NAME, SEMRESATTRS_SERVICE_VERSION, SEMRESATTRS_DEPLOYMENT_ENVIRONMENT } from '@opentelemetry/semantic-conventions';

/**
 * OpenTelemetry Tracing Setup
 * Configures distributed tracing as specified in Section 9 of the design document
 */
export function initializeTracing(): NodeSDK | null {
  // Only initialize if OTEL endpoint is configured
  const otlpEndpoint = process.env.OTEL_EXPORTER_OTLP_ENDPOINT;
  
  if (!otlpEndpoint && process.env.NODE_ENV !== 'production') {
    console.log('OpenTelemetry: OTLP endpoint not configured, skipping initialization');
    return null;
  }

  const traceExporter = new OTLPTraceExporter({
    url: otlpEndpoint || 'http://localhost:4318/v1/traces',
  });

  const sdk = new NodeSDK({
    serviceName: 'frontend-bff',
    traceExporter,
    instrumentations: [
      getNodeAutoInstrumentations({
        // Customize auto-instrumentation
        '@opentelemetry/instrumentation-http': {
          enabled: true,
        },
        '@opentelemetry/instrumentation-fastify': {
          enabled: true,
        },
      }),
    ],
  });

  try {
    sdk.start();
    console.log('OpenTelemetry: Tracing initialized successfully');
    return sdk;
  } catch (error) {
    console.error('OpenTelemetry: Failed to initialize tracing:', error);
    return null;
  }
}

/**
 * Graceful shutdown of tracing
 */
export async function shutdownTracing(sdk: NodeSDK | null): Promise<void> {
  if (sdk) {
    try {
      await sdk.shutdown();
      console.log('OpenTelemetry: Tracing shut down successfully');
    } catch (error) {
      console.error('OpenTelemetry: Error shutting down tracing:', error);
    }
  }
}
