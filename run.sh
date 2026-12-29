#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"

MODE="redis"
FORCE_BUILD=false
WITH_KEYCLOAK=false

for arg in "$@"; do
  case "$arg" in
    redis|in-memory)
      MODE="$arg"
      ;;
    --build)
      FORCE_BUILD=true
      ;;
    --keycloak)
      WITH_KEYCLOAK=true
      ;;
    -h|--help)
      echo "使い方: ./run.sh [redis|in-memory] [--build] [--keycloak]"
      echo "  redis       Redis キャッシュ/セッションモード（既定）"
      echo "  in-memory   インメモリモード"
      echo "  --build     起動前にフロントエンド (npm run build) と bootJar（./gradlew または gradle）を実行"
      echo "  --keycloak  ローカル Keycloak コンテナを起動/確認し OIDC ログインを有効化（既定は 127.0.0.1:8180、LAN 公開は KEYCLOAK_BIND_HOST=0.0.0.0）"
      exit 0
      ;;
    *)
      echo "不明な引数: $arg" >&2
      echo "使い方: ./run.sh [redis|in-memory] [--build] [--keycloak]" >&2
      exit 1
      ;;
  esac
done

JAR_PATH="build/libs/mail-viewer-0.0.1-SNAPSHOT.jar"

if [[ "$FORCE_BUILD" == "true" || ! -f "$JAR_PATH" ]]; then
  if [[ "$FORCE_BUILD" == "true" || ! -f "src/main/resources/static/index.html" || ! -f "src/main/resources/static/mobile/index.html" ]]; then
    if ! command -v npm >/dev/null 2>&1; then
      NVM_DIR="${NVM_DIR:-$HOME/.nvm}"
      if [[ -s "$NVM_DIR/nvm.sh" ]]; then
        set +u
        # shellcheck source=/dev/null
        . "$NVM_DIR/nvm.sh"
        set -u
      fi
    fi
    if [[ ! -d "frontend/node_modules" ]]; then
      (cd frontend && npm ci)
    fi
    (cd frontend && npm run build)
  fi
  if [[ -f "gradle/wrapper/gradle-wrapper.jar" ]]; then
    ./gradlew bootJar
  elif command -v gradle >/dev/null 2>&1; then
    gradle bootJar
  else
    echo "エラー: gradle/wrapper/gradle-wrapper.jar が存在せず、システムに gradle コマンドも見つかりません。" >&2
    exit 1
  fi
fi

# ローカル固有の環境変数・シークレットは .env.local から読み込む
if [[ -f ".env.local" ]]; then
  set -a
  # shellcheck source=/dev/null
  . ".env.local"
  set +a
fi

if [[ -z "${APP_SESSION_ENCRYPTION_KEY:-}" && -z "${APP_SESSION_ENCRYPTION_KEY_FILE:-}" ]]; then
  LOCAL_KEY_FILE="$(pwd)/.session-encryption-key.local"
  if [[ ! -s "$LOCAL_KEY_FILE" ]]; then
    echo "Generating local session encryption key: $LOCAL_KEY_FILE"
    (
      umask 077
      if command -v openssl >/dev/null 2>&1; then
        openssl rand -base64 32 > "$LOCAL_KEY_FILE"
      else
        head -c 32 /dev/urandom | base64 | tr -d '\r\n' > "$LOCAL_KEY_FILE"
        printf '\n' >> "$LOCAL_KEY_FILE"
      fi
    )
  fi
  export APP_SESSION_ENCRYPTION_KEY_FILE="$LOCAL_KEY_FILE"
fi

if [[ "$WITH_KEYCLOAK" == "true" ]]; then
  KEYCLOAK_BIND_HOST="${KEYCLOAK_BIND_HOST:-127.0.0.1}"
  KEYCLOAK_CHECK_HOST="$KEYCLOAK_BIND_HOST"
  if [[ "$KEYCLOAK_CHECK_HOST" == "0.0.0.0" ]]; then
    KEYCLOAK_CHECK_HOST="127.0.0.1"
  fi
  KEYCLOAK_NEEDS_RECREATE=false
  if command -v docker >/dev/null 2>&1 && docker container inspect mail-viewer-keycloak >/dev/null 2>&1; then
    KEYCLOAK_HOST_IP=$(docker inspect -f '{{with index .HostConfig.PortBindings "8080/tcp"}}{{(index . 0).HostIp}}{{end}}' mail-viewer-keycloak 2>/dev/null || true)
    EFFECTIVE_KEYCLOAK_HOST_IP="${KEYCLOAK_HOST_IP:-0.0.0.0}"
    if [[ "$EFFECTIVE_KEYCLOAK_HOST_IP" != "$KEYCLOAK_BIND_HOST" ]]; then
      echo "Keycloak bind host changed (${EFFECTIVE_KEYCLOAK_HOST_IP} -> ${KEYCLOAK_BIND_HOST}); recreating container..."
      KEYCLOAK_NEEDS_RECREATE=true
    fi
  fi
  if [[ "$KEYCLOAK_NEEDS_RECREATE" == "false" ]] && curl -fsS --max-time 3 "http://${KEYCLOAK_CHECK_HOST}:8180/realms/mail-viewer/.well-known/openid-configuration" >/dev/null 2>&1; then
    echo "Keycloak is already running on http://${KEYCLOAK_CHECK_HOST}:8180 (skipping start)."
  else
    KEYCLOAK_BIND_HOST="$KEYCLOAK_BIND_HOST" ./keycloak/start-keycloak.sh
  fi
  export OAUTH_KEYCLOAK_CLIENT_ID="${OAUTH_KEYCLOAK_CLIENT_ID:-mail-viewer-bff}"
  export OAUTH_KEYCLOAK_CLIENT_SECRET="${OAUTH_KEYCLOAK_CLIENT_SECRET:-mail-viewer-dev-secret}"
fi

if [[ "$MODE" == "in-memory" ]]; then
  export CACHE_TYPE="in-memory"
  export SESSION_STORE_TYPE="none"
else
  export CACHE_TYPE="redis"
  export SESSION_STORE_TYPE="redis"

  if command -v docker >/dev/null 2>&1 && docker container inspect mail-viewer-redis >/dev/null 2>&1; then
    REDIS_HOST_IP=$(docker inspect -f '{{with index .HostConfig.PortBindings "6379/tcp"}}{{(index . 0).HostIp}}{{end}}' mail-viewer-redis 2>/dev/null || true)
    if [[ "$REDIS_HOST_IP" != "127.0.0.1" ]]; then
      echo "警告: 既存の mail-viewer-redis コンテナは全インターフェース公開 (${REDIS_HOST_IP:-0.0.0.0}:6379) のままです。127.0.0.1 に絞るには docker rm -f mail-viewer-redis 後に再起動してください。" >&2
    fi
  fi

  if timeout 1 bash -c '</dev/tcp/127.0.0.1/6379' 2>/dev/null; then
    echo "Redis is already running on 127.0.0.1:6379 (skipping start)."
  else
    if ! command -v docker >/dev/null 2>&1; then
      echo "エラー: Redis (127.0.0.1:6379) が起動しておらず、docker コマンドも見つかりません。" >&2
      echo "インメモリモードで起動するには ./run.sh in-memory を実行してください。" >&2
      exit 1
    fi

    if docker container inspect mail-viewer-redis >/dev/null 2>&1; then
      echo "Starting existing Redis container (mail-viewer-redis)..."
      docker start mail-viewer-redis >/dev/null
    else
      echo "Creating and starting Redis container (mail-viewer-redis)..."
      docker run -d --name mail-viewer-redis -p 127.0.0.1:6379:6379 redis:7.4.12-alpine@sha256:7f7d30b7fdd09467bac58198a1f166dd69789d348d4fe859cccb20e0cf287fbe >/dev/null
    fi

    for _ in $(seq 1 25); do
      if timeout 1 bash -c '</dev/tcp/127.0.0.1/6379' 2>/dev/null; then
        break
      fi
      sleep 0.2
    done
  fi
fi

# 既存の Mail Viewer プロセスが起動中であれば停止する
EXISTING_PIDS=$(pgrep -f "java .*$JAR_PATH" || true)
if [[ -n "$EXISTING_PIDS" ]]; then
  echo "Stopping existing Mail Viewer process(es): $EXISTING_PIDS"
  kill $EXISTING_PIDS 2>/dev/null || true
  for _ in $(seq 1 30); do
    if ! pgrep -f "java .*$JAR_PATH" >/dev/null 2>&1; then
      break
    fi
    sleep 0.2
  done
  REMAINING_PIDS=$(pgrep -f "java .*$JAR_PATH" || true)
  if [[ -n "$REMAINING_PIDS" ]]; then
    echo "Force stopping remaining process(es): $REMAINING_PIDS"
    kill -9 $REMAINING_PIDS 2>/dev/null || true
    sleep 0.5
  fi
fi

echo "Starting Mail Viewer ($MODE mode)..."
exec java -jar "$JAR_PATH"
