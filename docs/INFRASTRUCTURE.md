# 6. インフラ・デプロイ構成仕様 (INFRASTRUCTURE.md)

本ドキュメントでは、Mail Viewer アプリケーションをクラウド環境で運用するためのインフラ定義、ロードバランサー連携、Redis 永続化サイドカー、および GitHub Actions による CI/CD 構成について定義します。

本リポジトリでは、以下の **2 つのクラウド構成** をサポートしています（アプリケーション本体および `redis/entrypoint.sh` は両構成で共通です）：

| 構成 | 実行環境 | 公開・認証方式 | Redis 永続化 | CI/CD トリガー |
| :--- | :--- | :--- | :--- | :--- |
| **GCP 構成**（[`terraform/gcp/`](../terraform/gcp/main.tf)） | Cloud Run v2（自動 0 台停止） | 固定 HTTPS URL ＋ 直接 IAP（Google ログイン） | GCS ボリュームマウント（30 日自動削除） | `main` プッシュ自動 / 手動 |
| **AWS + Cloudflared 構成**（[`terraform/aws/`](../terraform/aws/main.tf)） | ECS Fargate（手動・タイマー停止） | Cloudflared Quick Tunnel（Lambda / SNS 通知） | S3（`boto3` 同期・30 日自動削除） | 手動実行（`workflow_dispatch`） |

*(※更新方針: GCP（Cloud Run）構成を最新化しつつ、AWS 構成の記述も残します)*
*(※アプリケーション自体の設計については [ARCHITECTURE.md](./ARCHITECTURE.md) を参照してください)*

---

## 6.1 クラウドインフラ概要（GCP Cloud Run / AWS ECS Fargate）

### 1. GCP 構成（Cloud Run v2 マルチコンテナ + Cloud Storage + 直接 IAP）
[`terraform/gcp/`](../terraform/gcp/main.tf) および [`redis/`](../redis/entrypoint.sh) により、Cloud Run v2（`asia-northeast1`）上で以下の 2 コンテナを同居させるサーバーレス構成を提供しています。

1. **Ingress コンテナ (`mail-viewer`)**（Spring Boot + Vite 静的アセット / Port `8080` / `1 vCPU, 1536Mi`, `startup_cpu_boost = true`）
   * `depends_on = ["redis"]` により Redis の TCP `6379` 起動後に立ち上がり、`/actuator/health` でヘルスチェックを行います。
2. **サイドカーコンテナ (`redis`)**（`1 vCPU, 512Mi` / GCS ボリュームマウント `/mnt/gcs` 経由で `dump.rdb` 永続化）

* **自動スケール（0 台停止）**: `min_instance_count = 0` / `max_instance_count = 1` とし、Web アクセスがない状態が続くと（約 15 分前後で）自動的に 0 台停止します。アイドル中の課金を抑えるため `cpu_idle = true` を設定しています。
* **アクセス保護（Cloud Run 直接 IAP + カスタム OAuth クライアント）**: ロードバランサー不要（追加費用なし）で Cloud Run サービスに直接 IAP（`iap_enabled = true`, `launch_stage = "BETA"`）を有効化し、Google Auth Platform のカスタム OAuth クライアント（対象: 外部 / リダイレクト URI: `https://iap.googleapis.com/v1/oauth/clientIds/<CLIENT_ID>:handleRedirect`）および `roles/iap.httpsResourceAccessor` により、許可された Google アカウントのみがアプリへ到達できるよう保護しています。
* **コンテナイメージ保管**: Artifact Registry（Docker リポジトリ `mail-viewer`）を使用し、クリーンアップポリシーにより最新 2 世代を保持・古いタグなしイメージ（24 時間超）を削除して無料枠（`0.5 GB`）内に収めています。

### 2. AWS 構成（AWS ECS Fargate + Cloudflared Quick Tunnel）
[`terraform/aws/`](../terraform/aws/main.tf) および [`redis/`](../redis/entrypoint.sh) により、AWS ECS Fargate 上で単一タスク内に以下の 3 コンテナを同居させる軽量クラウド構成も提供しています。

1. **アプリコンテナ**（Spring Boot + Vite 静的アセット / Port `8080`）
2. **Redis サイドカーコンテナ**（S3 RDB スナップショット永続化対応）
3. **Cloudflared Quick Tunnel サイドカーコンテナ**（外部公開トンネル）
   * トンネル URL の自動検知・SNS 通知には [`notify_tunnel_url.py`](../terraform/aws/lambda/notify_tunnel_url.py)（AWS Lambda）を使用します。

#### Cloudflared Quick Tunnel 経由での SSE ストリーミング対応
`cloudflared`（Cloudflare Quick Tunnel）では `GET` リクエストのレスポンス全体が完了までエッジでバッファリングされる仕様制限があるため、メール一覧の SSE ストリーミング（`/api/messages/stream`）はフロントエンドから `POST` メソッドで接続し、レスポンスヘッダー（`Cache-Control: no-cache, no-transform`, `X-Accel-Buffering: no`）とコメントパディングを併用して即時配信を実現しています。

---

## 6.2 ロードバランサー（AWS ALB）とアプリ連携

本番インフラとして AWS ALB（Application Load Balancer）配下の ECS タスク / App Runner 等へデプロイする場合の設計・運用ポイントは以下のとおりです。

### 1. 死活監視（ヘルスチェック）
* AWS ALB のターゲットグループヘルスチェック、ECS タスクのコンテナヘルスチェック、または App Runner の死活監視パスとして Spring Boot Actuator の **`GET /actuator/health`** を指定します。

### 2. スティッキーセッションの位置づけ（セーフティネット）
* アプリケーション自体は完全ステートレス設計（[ARCHITECTURE.md 1.5](./ARCHITECTURE.md#15-実装済みハイブリッドキャッシュアーキテクチャインメモリ--redis-切り替え)）であり、Redis による分散セッション・キャッシュ共有時にはスティッキーセッションに依存しません。
* ただし、インフラ層（AWS ALB）でターゲットグループのスティッキーセッション（有効期限 3 時間、Duration-based Cookie）を有効化しておくことで、万が一の Redis 障害時に環境変数をインメモリモード（`SESSION_STORE_TYPE=none`, `CACHE_TYPE=in-memory`）へ縮退させた際も、同一クライアントが同一コンテナへルーティングされ続け、インメモリセッションを維持する**セーフティネット**として機能します。

### 3. 複数台（スケールアウト）構成時の ALB チェックリスト
1. `SESSION_STORE_TYPE=redis` を設定する（`none` の場合、別コンテナへの振り分けでログイン状態が失われます）。
2. **全コンテナで同一の `APP_SESSION_ENCRYPTION_KEY` を設定する**（未設定時はコンテナごとに一時鍵が生成され、別コンテナではセッション内パスワードを復号できません）。
3. ALB 配下でクライアント IP を正しく取得するため `server.forward-headers-strategy=native` 等を設定する（未設定だとログイン試行制限の IP 単位判定が ALB の IP に集約されます）。
4. ALB が `Host` ヘッダーを書き換えないこと（`SameOriginRequestFilter` が `Origin` と `Host` を照合するため）。

---

## 6.3 Redis サイドカー構成とスナップショット永続化（GCS / S3 両対応）

単一タスク / 単一インスタンス構成において、外部マネージド Redis（Cloud Memorystore / ElastiCache 等）を利用せずにキャッシュ永続化を実現するため、Redis サイドカーコンテナ（[`redis/entrypoint.sh`](../redis/entrypoint.sh)）を採用しています。

* **GCP モード（Cloud Storage ボリュームマウント：`REDIS_GCS_MOUNT_DIR`）**:
  * Cloud Run 第 2 世代実行環境（`EXECUTION_ENVIRONMENT_GEN2`）で GCS バケットを `/mnt/gcs` にマウントし、ローカルの `/data/dump.rdb` と同期します。
  * **起動時復元**: `/mnt/gcs/dump.rdb` が存在すれば `/data/dump.rdb` へコピーしてから `redis-server` を起動します。
  * **定期・終了時退避**: 稼働中の定期 `BGSAVE`（`REDIS_SYNC_INTERVAL_SECONDS=300`）および終了シグナル（`SIGTERM`）受信時の同期 `redis-cli SAVE` の後、一時ファイル（`dump.rdb.tmp`）経由のアトミックなリネーム（`mv -f`）で `/mnt/gcs/dump.rdb` へ安全に退避します。Cloud Run の終了猶予（10 秒）内に完了させるため、`SHUTDOWN_WAIT_MAX_SECONDS=3`・`SHUTDOWN_SETTLE_SECONDS=1` に短縮しています。
  * **バケット保持期限**: GCS バケットには 30 日間のライフサイクル削除ルール（`age = 30`）を設定しており、利用中は上書きごとに延長され、30 日以上未利用で放置された場合のみ自動削除されます。
* **AWS モード（S3：`REDIS_S3_BUCKET`）**:
  * 起動時に `boto3` で S3 から `dump.rdb` をダウンロードし、ECS タスク停止シグナル（`TERM` / `INT`）受信時はアプリコンテナの Graceful Shutdown 完了（`127.0.0.1:8080` のポートクローズ）を待機した上で同期 `redis-cli SAVE` を実行し、最新の `dump.rdb` を S3 へアップロードします。
* **セッションストアとキャッシュの役割分担**:
  * `SESSION_STORE_TYPE=none`（インメモリセッション、暗号化鍵管理不要・パスワードを GCS/S3 に残さない）としつつ、`CACHE_TYPE=redis` でローカルの Redis サイドカーをメールヘッダー・ドメイン情報・ソートインデックスキャッシュおよび振り分けルール保存先として活用し、再起動後も RDB 経由で即時復元します。
* **永続化状態の確認（`GET /api/debug/info`）**:
  * フロントエンドの「IMAPメールについて」モーダル（[`AboutModal.tsx`](../frontend/src/components/modals/AboutModal.tsx)）は、バックエンドの [`/api/debug/info`](../src/main/kotlin/com/example/mailapp/controller/DebugController.kt)（認証必須）が返す汎用 `sections` 配列を描画します。Redis 接続状態、`dbSize`、最終 RDB 保存日時、種類別・アカウント別のキー内訳、および非機密の環境変数一覧を確認できます。

---

## 6.4 CI/CD ワークフロー（GitHub Actions）とコンテナビルド

### 1. GitHub Actions ワークフロー（`.github/workflows/`）
* **GCP 用**
  * `gcp-ci-deploy.yml`: `main` ブランチへのプッシュ（または手動 `workflow_dispatch`）でバックエンドテスト（`gradle test`）・フロントエンド検証（`npm ci` / `npm run lint` / `npm test` / `npm run build`）・Trivy スキャン・ビルドを実行し、Workload Identity Federation（キーレス認証）で Artifact Registry へ Push 後、`gcloud run services update` でマルチコンテナの対象イメージのみを更新する自動デプロイワークフロー
* **AWS 用**
  * `aws-ci.yml`: 手動実行（`workflow_dispatch`）によるビルド・テスト（バックエンド・フロントエンド Vitest 含む）・AWS ECR Push ワークフロー
  * `aws-ecs-start.yml`: `AWS CI` 完了後（または手動実行）の AWS ECS タスク起動ワークフロー
  * `aws-ecs-stop.yml`: 手動実行による AWS ECS タスク停止ワークフロー

### 2. コンテナイメージビルド
* [`Dockerfile`](../Dockerfile)（プロジェクトルート）: ローカル・汎用コンテナ向けの 3 段階マルチステージビルド（Node.js 22 による静的ビルド → Gradle/JDK 25 による `bootJar` → `eclipse-temurin:25-jre-alpine` ランタイム）。
* [`.github/docker/Dockerfile.app`](../.github/docker/Dockerfile.app): Cloud Run / ECS Fargate デプロイ用アプリ Dockerfile（CI ランナー上でビルドした `app.jar` を格納）。

---

## 6.5 インフラ・CI/CD 関連ディレクトリ構成

```text
mail-viewer/
├── redis/                                # Redis サイドカーコンテナ定義（GCS / S3 RDB 永続化両対応）
│   ├── Dockerfile                        # Redis イメージ + Python/boto3 ランタイム
│   └── entrypoint.sh                     # GCS マウント / S3 からの dump.rdb 復元・定期同期・終了時退避
│
├── terraform/
│   ├── gcp/                              # GCP Cloud Run + GCS + Artifact Registry + IAP + WIF インフラ定義
│   │   ├── main.tf                       # API / Artifact Registry / GCS / Cloud Run v2 / IAP / WIF 定義
│   │   ├── variables.tf                  # プロジェクト ID・リージョン・リソース・IAP・IMAP/SMTP 変数定義
│   │   └── outputs.tf                    # Cloud Run URL・Artifact Registry・WIF 出力定義
│   │
│   └── aws/                              # AWS ECS Fargate + Cloudflared Quick Tunnel インフラ定義
│       ├── main.tf                       # VPC / ECR / ECS / IAM / S3 / SNS リソース定義
│       ├── variables.tf                  # 環境変数・デプロイ変数定義（IMAP/SMTP/通知先等）
│       ├── outputs.tf                    # ECR URL・S3 バケット・ECS クラスター出力定義
│       └── lambda/
│           └── notify_tunnel_url.py      # Cloudflared Quick Tunnel URL 検知・SNS 通知 Lambda
│
└── .github/                              # GitHub Actions ワークフロー・デプロイ用 Dockerfile
    ├── docker/
    │   └── Dockerfile.app                # Cloud Run / ECS Fargate デプロイ用アプリ Dockerfile
    └── workflows/                        # CI / デプロイワークフロー
        ├── gcp-ci-deploy.yml             # ビルド・テスト・Artifact Registry Push・Cloud Run 更新
        ├── aws-ci.yml                    # 手動実行用ビルド・テスト・AWS ECR Push ワークフロー
        ├── aws-ecs-start.yml             # AWS ECS タスク起動ワークフロー
        └── aws-ecs-stop.yml              # AWS ECS タスク停止ワークフロー
```
