#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"

CONTAINER_NAME="mail-viewer-keycloak"
REALM_FILE="$(pwd)/mail-viewer-realm.json"
KEYCLOAK_IMAGE="${KEYCLOAK_IMAGE:-quay.io/keycloak/keycloak:26.0@sha256:09a381c715ab0b111835b70f2905955274843a219c6f27efb348e4d9f4086858}"

if ! command -v docker >/dev/null 2>&1; then
  echo "エラー: docker コマンドが見つかりません。" >&2
  exit 1
fi

if docker container inspect "$CONTAINER_NAME" >/dev/null 2>&1; then
  echo "Recreating Keycloak container ($CONTAINER_NAME)..."
  docker rm -f "$CONTAINER_NAME" >/dev/null
fi

echo "Starting Keycloak container ($CONTAINER_NAME) on http://localhost:8180 ..."
docker run -d \
  --name "$CONTAINER_NAME" \
  -p 8180:8080 \
  --add-host=host.docker.internal:host-gateway \
  -e KC_BOOTSTRAP_ADMIN_USERNAME=admin \
  -e KC_BOOTSTRAP_ADMIN_PASSWORD=admin \
  -v "$REALM_FILE:/opt/keycloak/data/import/mail-viewer-realm.json:ro" \
  "$KEYCLOAK_IMAGE" \
  start-dev --import-realm >/dev/null

echo "Waiting for Keycloak OIDC discovery endpoint..."
for i in $(seq 1 90); do
  if curl -fsS --max-time 3 "http://localhost:8180/realms/mail-viewer/.well-known/openid-configuration" >/dev/null 2>&1; then
    echo "Keycloak is ready at http://localhost:8180 (realm: mail-viewer, demo user: demo / demo1234)"
    exit 0
  fi
  sleep 1
done

echo "エラー: Keycloak の起動がタイムアウトしました。docker logs $CONTAINER_NAME を確認してください。" >&2
exit 1
