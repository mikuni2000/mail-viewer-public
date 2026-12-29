#!/usr/bin/env bash
# GitHub Actions を使わず、手元から本番（GCP Cloud Run）へデプロイする
set -euo pipefail

cd "$(dirname "$0")"

usage() {
  echo "使い方: ./deploy-gcp.sh [--check]"
  echo "  （引数なし）  main の最新コミットを検査し、本番へデプロイ（Redis は redis/ に変更があるときだけ）"
  echo "  --check       手元の最新コミットの検査とイメージのビルドだけを行い、本番には反映しない"
}

CHECK_ONLY=false
for arg in "$@"; do
  case "$arg" in
    --check)
      CHECK_ONLY=true
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "不明な引数: $arg" >&2
      usage >&2
      exit 1
      ;;
  esac
done

REGION="asia-northeast1"
SERVICE="mail-viewer"
# .github/workflows/gcp-ci-deploy.yml の trivy-action が使う版に揃える
TRIVY_IMAGE="ghcr.io/aquasecurity/trivy:0.70.0@sha256:be1190afcb28352bfddc4ddeb71470835d16462af68d310f9f4bca710961a41e"

step() { printf '\n==> %s\n' "$1"; }
fail() { echo "エラー: $1" >&2; exit 1; }

SHA=$(git rev-parse HEAD)

if [[ "$CHECK_ONLY" == "false" ]]; then
  step "デプロイ対象を確認"
  [[ "$(git branch --show-current)" == "main" ]] || fail "main ブランチで実行してください。"
  [[ -z "$(git status --porcelain)" ]] || fail "未コミットの変更があります。"
  git fetch --quiet origin main
  [[ "$SHA" == "$(git rev-parse origin/main)" ]] || fail "手元の main が origin/main と一致していません。"

  PROJECT=$(gcloud config get-value project 2>/dev/null)
  [[ -n "$PROJECT" ]] || fail "gcloud のプロジェクトが設定されていません。"
  REGISTRY="$REGION-docker.pkg.dev/$PROJECT/mail-viewer"

  # 本番の Redis イメージのタグ（コミット SHA）から redis/ が変わったかを調べる。調べられなければ更新する
  REDIS_IMAGE=$(gcloud run services describe "$SERVICE" --region="$REGION" --project="$PROJECT" --format=json |
    jq -r '.spec.template.spec.containers[] | select(.name == "redis") | .image')
  DEPLOY_REDIS=true
  if git diff --quiet "${REDIS_IMAGE##*:}" "$SHA" -- redis 2>/dev/null; then
    DEPLOY_REDIS=false
  fi
  echo "コミット: $(git log -1 --format='%h %s')"
  echo "Redis の更新: $DEPLOY_REDIS"
fi

# 起動中のローカル本体の JAR や静的ファイルを上書きしないよう、別の作業ツリーでビルドする
WORK_DIR=$(mktemp -d)
REPO_DIR="$PWD"
cleanup() {
  cd "$REPO_DIR"
  git worktree remove --force "$WORK_DIR/src" 2>/dev/null || true
  rm -rf "$WORK_DIR"
}
trap cleanup EXIT
git worktree add --quiet --detach "$WORK_DIR/src" "$SHA"
SBOM_DIR="$REPO_DIR/build/sbom"
cd "$WORK_DIR/src"

TRIVY_CACHE="${XDG_CACHE_HOME:-$HOME/.cache}/trivy"
mkdir -p "$TRIVY_CACHE" "$SBOM_DIR"
trivy() {
  docker run --rm --user "$(id -u):$(id -g)" \
    -v "$PWD:/src:ro" -v "$TRIVY_CACHE:/cache" -v "$SBOM_DIR:/sbom" \
    "$TRIVY_IMAGE" fs --cache-dir /cache "$@"
}

check_backend() {
  ./gradlew test generateOpenApiSpec
}
check_frontend() {
  cd frontend
  npm ci
  npm run lint
  npm test
}
download_trivy_db() {
  trivy --download-db-only
}

# 互いに依存しない検査は同時に進め、出力が混ざらないよう終わってからまとめて表示する
step "バックエンドのテスト・フロントエンドの検査・脆弱性 DB の取得（同時に実行）"
JOBS=(check_backend check_frontend download_trivy_db)
PIDS=()
for job in "${JOBS[@]}"; do
  ( "$job" ) > "$WORK_DIR/$job.log" 2>&1 &
  PIDS+=("$!")
done
FAILED=()
for i in "${!JOBS[@]}"; do
  wait "${PIDS[$i]}" || FAILED+=("${JOBS[$i]}")
  step "${JOBS[$i]}"
  cat "$WORK_DIR/${JOBS[$i]}.log"
done
[[ ${#FAILED[@]} -eq 0 ]] || fail "失敗した検査: ${FAILED[*]}"

# ビルド結果は src/main/resources/static に出力されるため、バックエンドのテストと重ねない
step "フロントエンドのビルド"
(
  cd frontend
  npm run generate:api
  git diff --exit-code -- openapi.json src/api/schema.d.ts || fail "openapi.json / schema.d.ts が古くなっています。"
  npm run build
)

step "JAR のビルドと E2E テスト"
./gradlew bootJar
(
  cd frontend
  npx playwright install --only-shell chromium
  npm run test:e2e
)

step "脆弱性検査と SBOM の作成"
./gradlew -q -I .github/gradle/lockfile.init.gradle.kts dependencies --configuration productionRuntimeClasspath --write-locks > /dev/null
# 一覧がないか空だと Trivy はバックエンドを検査せずに成功してしまうため、ここで止める
grep -q '^[^#].*:.*:.*=productionRuntimeClasspath$' gradle.lockfile || fail "バックエンドの依存の一覧を作れませんでした。"
trivy --severity CRITICAL,HIGH --ignore-unfixed --exit-code 1 /src
trivy --format cyclonedx --output "/sbom/$SHA.cdx.json" /src

step "イメージのビルド"
mkdir docker-context
cp build/libs/mail-viewer-0.0.1-SNAPSHOT.jar docker-context/app.jar
build_app() { docker buildx build -f .github/docker/Dockerfile.app "$@" docker-context; }
build_redis() { docker buildx build "$@" redis; }

if [[ "$CHECK_ONLY" == "true" ]]; then
  build_app --output type=cacheonly
  build_redis --output type=cacheonly
  step "検査に成功しました（本番には反映していません）"
  exit 0
fi

gcloud auth configure-docker "$REGION-docker.pkg.dev" --quiet
build_app --push -t "$REGISTRY/mail-viewer:latest" -t "$REGISTRY/mail-viewer:$SHA"
DEPLOY_ARGS=(--container=mail-viewer --image="$REGISTRY/mail-viewer:$SHA")
if [[ "$DEPLOY_REDIS" == "true" ]]; then
  build_redis --push -t "$REGISTRY/mail-viewer-redis:latest" -t "$REGISTRY/mail-viewer-redis:$SHA"
  DEPLOY_ARGS+=(--container=redis --image="$REGISTRY/mail-viewer-redis:$SHA")
fi

step "本番へデプロイ"
# 新しいリビジョンが起動に失敗した場合、通信は前のリビジョンに流れたままになる
gcloud run services update "$SERVICE" --region="$REGION" --project="$PROJECT" "${DEPLOY_ARGS[@]}"
