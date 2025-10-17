# Point Service Dockerfile
FROM eclipse-temurin:21-jre-jammy

WORKDIR /app

# Install curl for health checks
USER root
RUN apt-get update && apt-get install -y curl && rm -rf /var/lib/apt/lists/*

# Copy the JAR file
COPY target/point-service-*.jar app.jar

# Create non-root user
RUN groupadd -r pointservice && useradd -r -g pointservice pointservice
RUN chown -R pointservice:pointservice /app
USER pointservice

# Expose port
EXPOSE 8086

# Health check
HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
  CMD curl -f http://localhost:8086/actuator/health || exit 1

# Run the application
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
