# ==============================================================================
# Stage 1: Frontend Build (Next.js SSG Export)
# ==============================================================================
FROM node:22.23.5-alpine@sha256:4e5e4d771c83a7427bf92fa7706b43a3bb0e0374ff2583319a4af2e46e05e694 AS frontend-builder
WORKDIR /app/frontend

COPY frontend/package*.json frontend/.npmrc ./
RUN npm ci

COPY frontend/ ./
# next.config.mjs の distDir: '../src/main/resources/static' に静的HTML/JS/CSSを出力
RUN npm run build

# ==============================================================================
# Stage 2: Backend Build (Spring Boot Gradle Package)
# ==============================================================================
FROM eclipse-temurin:27.0.1.1_4-jdk@sha256:aa7488aba88894cbf34bd8f278353741e7382aaa8e53599a21b74dde45bf5351 AS backend-builder
WORKDIR /app

# gradle-wrapper.jar がリポジトリに含まれないため Gradle 9.1.0 をインストール
RUN apt-get update && apt-get install -y --no-install-recommends curl unzip && rm -rf /var/lib/apt/lists/* \
    && curl -fsSL https://services.gradle.org/distributions/gradle-9.1.0-bin.zip -o /tmp/gradle.zip \
    && echo "a17ddd85a26b6a7f5ddb71ff8b05fc5104c0202c6e64782429790c933686c806  /tmp/gradle.zip" | sha256sum -c - \
    && unzip -q /tmp/gradle.zip -d /opt \
    && rm /tmp/gradle.zip \
    && ln -s /opt/gradle-9.1.0/bin/gradle /usr/local/bin/gradle

COPY settings.gradle.kts build.gradle.kts ./
COPY gradle/verification-metadata.xml ./gradle/verification-metadata.xml
# 依存ライブラリの事前キャッシュ
RUN gradle dependencies --no-daemon || true

COPY src ./src
# Stage 1 でビルドされた最新のフロントエンド成果物を Spring Boot 静的リソース配下に配置
COPY --from=frontend-builder /app/src/main/resources/static ./src/main/resources/static

# Spring Boot 単一実行可能 JAR のパッケージング
RUN gradle bootJar --no-daemon

# ==============================================================================
# Stage 3: Production Runtime (軽量 JRE 25 + Spring Boot AppCDS)
# ==============================================================================
FROM eclipse-temurin:27.0.1.1_4-jre-alpine@sha256:51f686a5322c0b762dff27e8e94b4b6582d7e71321d3a23b1f3c53b4078aabc5 AS runner
WORKDIR /app

# セキュリティのための非rootユーザー実行
RUN addgroup -S appgroup && adduser -S appuser -G appgroup && chown appuser:appgroup /app

# Java 実行時オプション（CDS アーカイブ生成時と実行時でフラグを一致させる）
ENV JAVA_OPTS="-Dfile.encoding=UTF-8 -XX:+UseZGC -XX:+ZGenerational -Duser.timezone=Asia/Tokyo"

# Stage 2 で生成された実行可能 JAR を配置し、AppCDS 用に展開・アーカイブ生成
COPY --from=backend-builder --chown=appuser:appgroup /app/build/libs/*.jar app.jar
USER appuser

RUN java -Djarmode=tools -jar app.jar extract --destination application \
    && rm -f app.jar \
    && SESSION_STORE_TYPE=none \
       CACHE_TYPE=in-memory \
       LOG_FILE=/tmp/cds-train.log \
       java $JAVA_OPTS -XX:ArchiveClassesAtExit=/app/application/application.jsa -Dspring.context.exit=onRefresh -jar /app/application/app.jar \
    && rm -f /tmp/cds-train.log

# サーバー待受ポート
EXPOSE 8080

# コンテナ死活監視ヘルスチェック（AWS ECS / App Runner / ALB / Docker対応）
HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --retries=3 \
  CMD wget -qO- http://localhost:8080/actuator/health | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["sh", "-c", "if [ -n \"$AUTO_STOP_SECONDS\" ] && [ \"$AUTO_STOP_SECONDS\" -gt 0 ] 2>/dev/null; then java $JAVA_OPTS -XX:SharedArchiveFile=/app/application/application.jsa -jar /app/application/app.jar & PID=$!; trap 'kill -TERM $PID' TERM INT; (sleep \"$AUTO_STOP_SECONDS\" && echo \"Auto-stopping container after ${AUTO_STOP_SECONDS}s...\" && kill -TERM $PID 2>/dev/null && sleep 35 && kill -KILL $PID 2>/dev/null) & wait $PID; else exec java $JAVA_OPTS -XX:SharedArchiveFile=/app/application/application.jsa -jar /app/application/app.jar; fi"]
