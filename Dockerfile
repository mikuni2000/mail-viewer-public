# ==============================================================================
# Stage 1: Frontend Build (Vite MPA)
# ==============================================================================
FROM node:26.15.1-alpine@sha256:5f34ae846dc28d3666d2929d94301a3cf79ca946c36f467525ee869dfb171e33 AS frontend-builder
WORKDIR /app/frontend

COPY frontend/package*.json frontend/.npmrc ./
RUN npm ci

COPY frontend/ ./
ARG GIT_COMMIT=
# vite.config.ts の build.outDir: '../src/main/resources/static' に静的HTML/JS/CSSを出力
RUN npm run build

# ==============================================================================
# Stage 2: Backend Build (Spring Boot Gradle Package)
# ==============================================================================
FROM eclipse-temurin:25.0.5.1_2-jdk@sha256:a3004be8af9de358fb952d3535a3c3475d16d32430b9dff29f91a6fb8f9c8677 AS backend-builder
WORKDIR /app

# 依存キャッシュのレイヤーを分けるため、ラッパーではなく Gradle 9.9.4 を直接インストール（更新時は gradle-wrapper.properties と揃える）
RUN apt-get update && apt-get install -y --no-install-recommends curl unzip && rm -rf /var/lib/apt/lists/* \
    && curl -fsSL https://services.gradle.org/distributions/gradle-9.9.4-bin.zip -o /tmp/gradle.zip \
    && echo "b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b  /tmp/gradle.zip" | sha256sum -c - \
    && unzip -q /tmp/gradle.zip -d /opt \
    && rm /tmp/gradle.zip \
    && ln -s /opt/gradle-9.9.4/bin/gradle /usr/local/bin/gradle

COPY settings.gradle.kts build.gradle.kts ./
COPY gradle/verification-metadata.xml ./gradle/verification-metadata.xml
# 依存ライブラリの事前キャッシュ
RUN gradle dependencies --no-daemon || true

COPY src ./src
# Stage 1 でビルドされた最新のフロントエンド成果物を Spring Boot 静的リソース配下に配置
COPY --from=frontend-builder /app/src/main/resources/static ./src/main/resources/static
ARG GIT_COMMIT=

# Spring Boot 単一実行可能 JAR のパッケージング
RUN gradle bootJar --no-daemon

# ==============================================================================
# Stage 3: Production Runtime (軽量 JRE 25 + Spring Boot AppCDS)
# ==============================================================================
FROM eclipse-temurin:25.0.5.1_2-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89 AS runner
WORKDIR /app

# セキュリティのための非rootユーザー実行
RUN addgroup -S appgroup && adduser -S appuser -G appgroup && chown appuser:appgroup /app

# Java 実行時オプション（CDS アーカイブ生成時と実行時でフラグを一致させる）
ENV JAVA_OPTS="-Dfile.encoding=UTF-8 -XX:+UseZGC -Duser.timezone=Asia/Tokyo"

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
