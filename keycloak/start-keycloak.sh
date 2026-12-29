#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"

CONTAINER_NAME="mail-viewer-keycloak"
REALM_FILE="$(pwd)/mail-viewer-realm.json"
KEYCLOAK_IMAGE="${KEYCLOAK_IMAGE:-quay.io/keycloak/keycloak:26.8.4@sha256:d6fa62cdbf02f731d58ecc23d26dc90d3696a7bd839d6452189ad19b454bb165}"
KEYCLOAK_BIND_HOST="${KEYCLOAK_BIND_HOST:-127.0.0.1}"
KEYCLOAK_CHECK_HOST="$KEYCLOAK_BIND_HOST"
if [[ "$KEYCLOAK_CHECK_HOST" == "0.0.0.0" ]]; then
  KEYCLOAK_CHECK_HOST="127.0.0.1"
fi

if ! command -v docker >/dev/null 2>&1; then
  echo "エラー: docker コマンドが見つかりません。" >&2
  exit 1
fi

if docker container inspect "$CONTAINER_NAME" >/dev/null 2>&1; then
  echo "Recreating Keycloak container ($CONTAINER_NAME)..."
  docker rm -f "$CONTAINER_NAME" >/dev/null
fi

echo "Starting Keycloak container ($CONTAINER_NAME) on http://${KEYCLOAK_BIND_HOST}:8180 ..."
docker run -d \
  --name "$CONTAINER_NAME" \
  -p "${KEYCLOAK_BIND_HOST}:8180:8080" \
  --add-host=host.docker.internal:host-gateway \
  -e KC_BOOTSTRAP_ADMIN_USERNAME=admin \
  -e KC_BOOTSTRAP_ADMIN_PASSWORD=admin \
  -v "$REALM_FILE:/opt/keycloak/data/import/mail-viewer-realm.json:ro" \
  "$KEYCLOAK_IMAGE" \
  start-dev --import-realm >/dev/null

echo "Waiting for Keycloak OIDC discovery endpoint..."
for i in $(seq 1 90); do
  if curl -fsS --max-time 3 "http://${KEYCLOAK_CHECK_HOST}:8180/realms/mail-viewer/.well-known/openid-configuration" >/dev/null 2>&1; then
    echo "Keycloak is ready at http://${KEYCLOAK_CHECK_HOST}:8180 (bind: ${KEYCLOAK_BIND_HOST}:8180, realm: mail-viewer, demo user: demo / demo1234)"
    exit 0
  fi
  sleep 1
done

echo "エラー: Keycloak の起動がタイムアウトしました。docker logs $CONTAINER_NAME を確認してください。" >&2
exit 1
