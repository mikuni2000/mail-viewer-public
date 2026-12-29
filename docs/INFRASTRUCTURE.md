# 6. インフラ・デプロイ構成仕様 (INFRASTRUCTURE.md)

本ドキュメントでは、Mail Viewer アプリケーションをクラウド環境で運用するためのインフラ定義、ロードバランサー連携、Redis 永続化サイドカー、および GitHub Actions による CI/CD 構成について定義します。

本リポジトリでは、以下の **2 つのクラウド構成** をサポートしています（アプリケーション本体および `redis/entrypoint.sh` は両構成で共通です）：

| 構成 | 実行環境 | 公開・認証方式 | Redis 永続化 | CI/CD トリガー |
| :--- | :--- | :--- | :--- | :--- |
| **GCP 構成**（[`terraform/gcp/`](../terraform/gcp/main.tf)） | Cloud Run v2（自動 0 台停止） | 固定 HTTPS URL ＋ 直接 IAP（Google ログイン） | GCS ボリュームマウント（30 日自動削除） | 手動（手元の `deploy-gcp.sh` / `workflow_dispatch`） |
| **AWS + Cloudflared 構成**（[`terraform/aws/`](../terraform/aws/main.tf)） | ECS Fargate（手動・タイマー停止） | Cloudflared Quick Tunnel（Lambda / SNS 通知） | S3（`boto3` 同期・30 日自動削除） | 手動実行（`workflow_dispatch`） |

*(※更新方針: GCP（Cloud Run）構成を最新化しつつ、AWS 構成の記述も残します)*
*(※アプリケーション自体の設計については [ARCHITECTURE.md](./ARCHITECTURE.md) を参照してください)*

---

## 前提と割り切り

個人で開発し、個人で利用するアプリのため、可用性や運用の厳密さよりも、費用の安さと構成の単純さを優先しています。

* **使わないときは 0 台、使うときも 1 台で動かす**: 使わない間の費用を抑えるため。停止後の初回アクセスは起動を待つ。
* **CPU はリクエストの処理中だけ割り当てる**: 待機中の費用を抑えるため。応答を終えた後の処理は進まないものとして作る。メール詳細の送り方はこれに合わせている（[ARCHITECTURE.md](./ARCHITECTURE.md) の 1.6）。
* **Redis はアプリと同居させ、永続データも置く**: DB やマネージド Redis の費用を省くため。異常終了すると直近の変更が、30 日以上使わないと振り分けルールやアカウント保管庫（Vault）も含めて失われる。
* **監視や通知は置かない**: 障害には利用時に気づければよいため。
* **Terraform の状態は手元で管理する**: 構成を変更するのが 1 人だけのため。
* **検証環境を置かず、本番へ直接デプロイする**: 検証環境の費用と手間を省くため。確認は PR の CI とデプロイ時のテストで行う。
* **`main` へのマージではデプロイせず、手動で行う**: GitHub Actions の無料枠を節約するため。手元からは `deploy-gcp.sh`、手元の PC を使えないときは GitHub Actions の手動実行を使う。

### 費用をかけられるようになったら

* **常に 1 台以上を動かし、CPU を常に割り当てる**: 起動待ちがなくなる。応答を終えた後の処理も進むので、メール詳細はフォルダーを裏で閉じる形にでき、JSON を 1 行で先に送る仕組みは外せる。
* **Redis をアプリから切り離す**: マネージド Redis などにし、異常終了で失われにくくする。台数を増やす場合は、全台で共有するために必須となる。
* **振り分けルールや Vault を DB に移す**: 消えると困るデータなので、失われてもよいキャッシュと保存先を分ける。
* **監視・通知と検証環境を用意し、Terraform の状態を共有の場所に置く**: 利用者や開発者が増えると、気づいた人が対応する運用では足りなくなるため。

台数を増やす場合の設定は [ARCHITECTURE.md 1.5](./ARCHITECTURE.md#複数台構成にするときのチェックリスト) を参照。

---

## 6.1 クラウドインフラ概要（GCP Cloud Run / AWS ECS Fargate）

### 1. GCP 構成（Cloud Run v2 マルチコンテナ + Cloud Storage + 直接 IAP）
[`terraform/gcp/`](../terraform/gcp/main.tf) および [`redis/`](../redis/entrypoint.sh) により、Cloud Run v2 上で以下の 2 コンテナを同居させるサーバーレス構成を提供しています（サイジングや保持世代数などの具体値は [`terraform/gcp/main.tf`](../terraform/gcp/main.tf)・[`variables.tf`](../terraform/gcp/variables.tf) を参照）。

1. **Ingress コンテナ (`mail-viewer`)**: Spring Boot + Vite 静的アセット。Redis の起動完了後に立ち上がり（`depends_on`）、`/actuator/health` で起動確認を行います。
2. **サイドカーコンテナ (`redis`)**: GCS ボリュームマウント経由で `dump.rdb` を永続化します。

* **自動スケール（0 台停止）**: 最小 0 台・最大 1 台とし、アクセスがない状態が続くと自動的に 0 台停止します。待機中の課金を抑えるため、リクエスト処理中のみ CPU を割り当てます。
* **アクセス保護（Cloud Run 直接 IAP + カスタム OAuth クライアント）**: ロードバランサー不要（追加費用なし）で Cloud Run サービスに直接 IAP を有効化し、Google Auth Platform のカスタム OAuth クライアント（対象: 外部 / リダイレクト URI: `https://iap.googleapis.com/v1/oauth/clientIds/<CLIENT_ID>:handleRedirect`）および `roles/iap.httpsResourceAccessor` により、許可された Google アカウントのみがアプリへ到達できるよう保護しています。
* **コンテナイメージ保管**: Artifact Registry を使用し、クリーンアップポリシーで旧世代やタグなしイメージを自動削除して無料枠（`0.5 GB`）内に収めています。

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

### 2. 複数台（スケールアウト）構成
* ターゲットグループのスティッキーセッション（Duration-based Cookie、有効期限 3 時間）を有効にすることを推奨します。スティッキーにしない場合の支障と、複数台構成のチェックリストは [ARCHITECTURE.md 1.5](./ARCHITECTURE.md#4-台数ごとの構成とスティッキーセッション) を参照してください。

---

## 6.3 Redis サイドカー構成とスナップショット永続化（GCS / S3 両対応）

単一タスク / 単一インスタンス構成において、外部マネージド Redis（Cloud Memorystore / ElastiCache 等）を利用せずにキャッシュ永続化を実現するため、Redis サイドカーコンテナ（[`redis/entrypoint.sh`](../redis/entrypoint.sh)）を採用しています。

* **GCP モード（Cloud Storage ボリュームマウント：`REDIS_GCS_MOUNT_DIR`）**:
  * Cloud Run 第 2 世代実行環境で GCS バケットをマウントし、ローカルの `/data/dump.rdb` と同期します（同期・終了待機の秒数は [`terraform/gcp/main.tf`](../terraform/gcp/main.tf) を参照）。
  * **起動時復元**: マウント先に `dump.rdb` が存在すればローカルへコピーしてから `redis-server` を起動します。
  * **定期・終了時退避**: 稼働中の定期 `BGSAVE` および終了シグナル（`SIGTERM`）受信時の同期 `redis-cli SAVE` の後、一時ファイル経由のアトミックなリネーム（失敗時は直接コピー）で GCS へ退避します。Cloud Run の終了猶予（10 秒）内に完了させるため、アプリ終了待機時間を短縮しています。
  * **バケット保持期限**: GCS バケットには 30 日間のライフサイクル削除ルールを設定しており、利用中は上書きごとに延長され、30 日以上未利用で放置された場合のみ自動削除されます。
* **AWS モード（S3：`REDIS_S3_BUCKET`）**:
  * 起動時に `boto3` で S3 から `dump.rdb` をダウンロードし、ECS タスク停止シグナル（`TERM` / `INT`）受信時はアプリコンテナの Graceful Shutdown 完了（`127.0.0.1:8080` のポートクローズ）を待機した上で同期 `redis-cli SAVE` を実行し、最新の `dump.rdb` を S3 へアップロードします。
* **メモリ不足時の追い出し（GCP / AWS 共通）**: `volatile-lru` を指定し、TTL 付きのキャッシュ類だけを対象にします。TTL のない振り分けルール（`mail:sort-rules:*`）は追い出されません。
* **セッションの保存先**: GCP は、0 台停止後もログインを保つため `SESSION_STORE_TYPE=redis` とします。暗号化したパスワードが GCS に残るため、鍵は Secret Manager で分けて管理します（AWS は `none`）。
* **永続化状態の確認**: 稼働中の Redis 接続状態・最終 RDB 保存日時・キー内訳は、認証済みセッションから `GET /api/debug/info`（アプリ内の「IMAPメールについて」モーダル）で確認できます。

---

## 6.4 CI/CD ワークフロー（GitHub Actions）とコンテナビルド

### 1. GitHub Actions ワークフロー（`.github/workflows/`）
* **共通**
  * `ci.yml`: プルリクエストの作成・更新時に、バックエンドの検査と、フロントエンドの検査・Playwright E2E テストを 2 つのジョブで並列実行する検証用ワークフロー（OpenAPI / `schema.d.ts` の整合チェックを含む。無料枠はジョブごとに分単位で切り上げて数えられるため、同じビルドを使うフロントエンドと E2E は分けない。デプロイはしない。文書だけの変更では省略。`main` へのプッシュ時は何も実行しない）。
* **GCP 用**
  * `gcp-ci-deploy.yml`: 手動実行（`workflow_dispatch`・既定はアプリのみ）でテスト（E2E と OpenAPI 整合チェックを除く）・Trivy スキャン・SBOM 生成・ビルドを実行し、Workload Identity Federation（キーレス認証・`main` ブランチのみ許可）で Artifact Registry へ Push 後、`gcloud run services update` で選んだコンテナイメージを更新するデプロイワークフロー。
  * [`deploy-gcp.sh`](../deploy-gcp.sh)（ワークフローではなく手元で実行）: GitHub Actions を使わず、`gcloud` のログイン情報で同じ検査とデプロイを行う。E2E と OpenAPI 整合チェックも含む。`--check` を付けると本番に反映しない。
* **AWS 用**
  * `aws-ci.yml`: 手動実行（`workflow_dispatch`）によるテスト・Trivy スキャン・SBOM 生成・AWS ECR Push ワークフロー。
  * `aws-ecs-start.yml`: `AWS CI` 完了後（または手動実行）の AWS ECS タスク起動ワークフロー。
  * `aws-ecs-stop.yml`: 手動実行による AWS ECS タスク停止ワークフロー。

### 2. コンテナイメージビルド
* [`Dockerfile`](../Dockerfile)（プロジェクトルート）: ローカル・汎用コンテナ向けの 3 段階マルチステージビルド（フロントエンド静的ビルド → `bootJar` 生成 → 軽量 JRE＋AppCDS ランタイム）。
* [`.github/docker/Dockerfile.app`](../.github/docker/Dockerfile.app): Cloud Run / ECS Fargate デプロイ用（CI ランナーまたは手元でビルドした `app.jar` を格納して AppCDS を生成）。
