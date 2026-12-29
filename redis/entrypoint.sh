#!/bin/sh
set -eu

DATA_DIR="/data"
DUMP_FILE="${DATA_DIR}/dump.rdb"
S3_BUCKET="${REDIS_S3_BUCKET:-}"
S3_KEY="${REDIS_S3_KEY:-redis/dump.rdb}"
GCS_MOUNT_DIR="${REDIS_GCS_MOUNT_DIR:-}"
GCS_FILENAME="${REDIS_GCS_FILENAME:-dump.rdb}"
GCS_SYNC_INTERVAL="${REDIS_SYNC_INTERVAL_SECONDS:-300}"
REDIS_MAXMEMORY="${REDIS_MAXMEMORY:-128mb}"
APP_PORT="${APP_PORT:-8080}"
SHUTDOWN_WAIT_MAX_SECONDS="${SHUTDOWN_WAIT_MAX_SECONDS:-22}"
SHUTDOWN_SETTLE_SECONDS="${SHUTDOWN_SETTLE_SECONDS:-2}"

mkdir -p "$DATA_DIR"

GCS_SNAPSHOT_PATH=""
if [ -n "$GCS_MOUNT_DIR" ]; then
  mkdir -p "$GCS_MOUNT_DIR"
  GCS_SNAPSHOT_PATH="${GCS_MOUNT_DIR}/${GCS_FILENAME}"
fi

# --- 起動時スナップショット復元 ---
if [ -n "$GCS_SNAPSHOT_PATH" ]; then
  if [ -f "$GCS_SNAPSHOT_PATH" ]; then
    echo "Restoring Redis snapshot from ${GCS_SNAPSHOT_PATH}..."
    cp "$GCS_SNAPSHOT_PATH" "$DUMP_FILE"
    echo "Restored snapshot ($(wc -c < "$DUMP_FILE") bytes) to ${DUMP_FILE}"
  else
    echo "No existing snapshot found at ${GCS_SNAPSHOT_PATH}; starting with an empty dataset."
  fi
elif [ -n "$S3_BUCKET" ]; then
  echo "Restoring Redis snapshot from s3://${S3_BUCKET}/${S3_KEY}..."
  python3 - "$S3_BUCKET" "$S3_KEY" "$DUMP_FILE" <<'PYEOF'
import sys
import boto3
from botocore.exceptions import ClientError

bucket, key, dest = sys.argv[1], sys.argv[2], sys.argv[3]
s3 = boto3.client("s3")
try:
    s3.download_file(bucket, key, dest)
    print(f"Restored snapshot to {dest}")
except ClientError as e:
    code = e.response.get("Error", {}).get("Code", "")
    if code in ("404", "NoSuchKey", "NotFound"):
        print("No existing snapshot found in S3; starting with an empty dataset.")
    else:
        print(f"Failed to download snapshot from S3: {e}", file=sys.stderr)
        sys.exit(1)
PYEOF
fi

# TTL のない振り分けルールがメモリ不足時に消えないよう、TTL 付きのキャッシュだけを追い出し対象にする
redis-server \
  --dir "$DATA_DIR" \
  --dbfilename dump.rdb \
  --appendonly no \
  --save "" \
  --maxmemory "$REDIS_MAXMEMORY" \
  --maxmemory-policy volatile-lru &
REDIS_PID=$!

sync_gcs_snapshot() {
  if [ ! -f "$DUMP_FILE" ]; then
    return 0
  fi
  TMP_PATH="${GCS_SNAPSHOT_PATH}.tmp"
  if cp "$DUMP_FILE" "$TMP_PATH" 2>/dev/null && mv -f "$TMP_PATH" "$GCS_SNAPSHOT_PATH" 2>/dev/null; then
    echo "Synced snapshot ($(wc -c < "$DUMP_FILE") bytes) to ${GCS_SNAPSHOT_PATH}"
  else
    rm -f "$TMP_PATH" 2>/dev/null || true
    cp "$DUMP_FILE" "$GCS_SNAPSHOT_PATH"
    echo "Synced snapshot ($(wc -c < "$DUMP_FILE") bytes) to ${GCS_SNAPSHOT_PATH}"
  fi
}

# --- 稼働中の定期バックグラウンド同期 (GCS マウント時) ---
SYNC_PID=""
if [ -n "$GCS_SNAPSHOT_PATH" ] && [ "$GCS_SYNC_INTERVAL" -gt 0 ] 2>/dev/null; then
  (
    while kill -0 "$REDIS_PID" 2>/dev/null; do
      sleep "$GCS_SYNC_INTERVAL" &
      wait $! 2>/dev/null || break
      kill -0 "$REDIS_PID" 2>/dev/null || break

      PREV_SAVE=$(redis-cli LASTSAVE 2>/dev/null || echo "")
      if redis-cli BGSAVE >/dev/null 2>&1; then
        i=0
        while [ "$i" -lt 15 ]; do
          CURR_SAVE=$(redis-cli LASTSAVE 2>/dev/null || echo "")
          if [ -n "$CURR_SAVE" ] && [ "$CURR_SAVE" != "$PREV_SAVE" ]; then
            break
          fi
          i=$((i + 1))
          sleep 1
        done
        sync_gcs_snapshot || true
      fi
    done
  ) &
  SYNC_PID=$!
fi

SHUTTING_DOWN=0

wait_for_app_shutdown() {
  if [ "$SHUTDOWN_WAIT_MAX_SECONDS" -le 0 ] 2>/dev/null; then
    return 0
  fi
  python3 - "$APP_PORT" "$SHUTDOWN_WAIT_MAX_SECONDS" <<'PYEOF'
import socket
import sys
import time

port = int(sys.argv[1])
max_wait = int(sys.argv[2])
deadline = time.monotonic() + max_wait

while time.monotonic() < deadline:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
        s.settimeout(0.5)
        if s.connect_ex(("127.0.0.1", port)) != 0:
            print(f"Port {port} is closed; app shutdown detected.")
            sys.exit(0)
    time.sleep(1)

print(f"Timed out waiting {max_wait}s for port {port} to close; proceeding with snapshot.")
PYEOF
}

upload_s3_snapshot() {
  python3 - "$S3_BUCKET" "$S3_KEY" "$DUMP_FILE" <<'PYEOF'
import os
import sys
import boto3

bucket, key, src = sys.argv[1], sys.argv[2], sys.argv[3]
if not os.path.exists(src):
    print(f"Snapshot file {src} not found; skipping S3 upload.")
    sys.exit(0)

s3 = boto3.client("s3")
s3.upload_file(src, bucket, key)
print(f"Uploaded snapshot ({os.path.getsize(src)} bytes) to s3://{bucket}/{key}")
PYEOF
}

handle_signal() {
  if [ "$SHUTTING_DOWN" -eq 1 ]; then
    return
  fi
  SHUTTING_DOWN=1

  if [ -n "$SYNC_PID" ]; then
    kill "$SYNC_PID" 2>/dev/null || true
  fi

  echo "Received shutdown signal; waiting for mail-viewer to finish graceful shutdown..."
  wait_for_app_shutdown
  if [ "$SHUTDOWN_SETTLE_SECONDS" -gt 0 ] 2>/dev/null; then
    sleep "$SHUTDOWN_SETTLE_SECONDS"
  fi

  echo "Running synchronous redis-cli SAVE..."
  redis-cli SAVE

  if [ -n "$GCS_SNAPSHOT_PATH" ]; then
    echo "Saving Redis snapshot to ${GCS_SNAPSHOT_PATH}..."
    sync_gcs_snapshot
  elif [ -n "$S3_BUCKET" ]; then
    echo "Uploading Redis snapshot to s3://${S3_BUCKET}/${S3_KEY}..."
    upload_s3_snapshot
  fi

  echo "Shutting down redis-server..."
  redis-cli shutdown nosave || kill -TERM "$REDIS_PID" 2>/dev/null || true
  wait "$REDIS_PID" 2>/dev/null || true
  exit 0
}

trap 'handle_signal' TERM INT

while kill -0 "$REDIS_PID" 2>/dev/null; do
  wait "$REDIS_PID" || break
done
