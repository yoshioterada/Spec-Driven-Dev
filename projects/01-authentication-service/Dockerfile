# Microsoft Build of OpenJDK 21 JRE を使用
FROM mcr.microsoft.com/openjdk/jdk:21-ubuntu

# 非rootユーザーの作成
RUN groupadd -r appuser && useradd -r -g appuser appuser

# 作業ディレクトリの設定
WORKDIR /app

# 依存関係とタイムゾーン設定
RUN apt-get update && \
    apt-get install -y --no-install-recommends \
        curl \
        tzdata \
    && rm -rf /var/lib/apt/lists/* \
    && ln -sf /usr/share/zoneinfo/Asia/Tokyo /etc/localtime

# ファイル権限の設定
RUN chown -R appuser:appuser /app

# 非rootユーザーに切り替え
USER appuser

# アプリケーションファイルのコピー
COPY target/authentication-service-*.jar app.jar

# ポート公開
EXPOSE 8080

# ヘルスチェック設定
HEALTHCHECK --interval=30s --timeout=3s --start-period=60s --retries=3 \
    CMD curl -f http://localhost:8080/actuator/health/readiness || exit 1

# JVM オプションの設定（Virtual Threads、メモリ最適化）
ENV JAVA_OPTS="-XX:+UseZGC \
               -XX:+UnlockExperimentalVMOptions \
               -XX:+UseTransparentHugePages \
               -XX:MaxRAMPercentage=75.0 \
               -XX:+HeapDumpOnOutOfMemoryError \
               -XX:HeapDumpPath=/tmp/heapdump.hprof \
               -Djava.security.egd=file:/dev/./urandom \
               -Dspring.profiles.active=production,azure"

# エントリーポイント
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]