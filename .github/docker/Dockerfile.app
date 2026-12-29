# ==============================================================================
# Prebuilt Runtime Image (CI ランナー上でビルド済みの app.jar を格納する軽量イメージ + AppCDS)
# ==============================================================================
FROM eclipse-temurin:25.0.5.1_2-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89 AS runner
WORKDIR /app

# セキュリティのための非rootユーザー実行
RUN addgroup -S appgroup && adduser -S appuser -G appgroup && chown appuser:appgroup /app

# Java 実行時オプション（CDS アーカイブ生成時と実行時でフラグを一致させる）
ENV JAVA_OPTS="-Dfile.encoding=UTF-8 -XX:+UseZGC -XX:+ZGenerational -Duser.timezone=Asia/Tokyo"

# ランナー側で生成された実行可能 JAR を配置し、AppCDS 用に展開・アーカイブ生成
COPY --chown=appuser:appgroup app.jar app.jar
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
