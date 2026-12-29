# 6. インフラ・デプロイ構成仕様 (INFRASTRUCTURE.md)

本ドキュメントでは、Mail Viewer アプリケーションをクラウド環境で運用するためのインフラ定義、ロードバランサー連携、Redis 永続化サイドカー、および GitHub Actions による CI/CD 構成について定義します。

本リポジトリでは、以下の **2 つのクラウド構成** をサポートしています（アプリケーション本体および `redis/entrypoint.sh` は両構成で共通です）：

| 構成 | 実行環境 | 公開・認証方式 | Redis 永続化 | CI/CD トリガー |
| :--- | :--- | :--- | :--- | :--- |
| **GCP 構成**（[`terraform/gcp/`](../terraform/gcp/main.tf)） | Cloud Run v2（自動 0 台停止） | 固定 HTTPS URL ＋ 直接 IAP（Google ログイン） | GCS ボリュームマウント（30 日自動削除） | 手動（手元の `deploy-gcp.sh` / `workflow_dispatch`） |
| **AWS + Cloudflared 構成**（[`terraform/aws/`](../terraform/aws/main.tf)） | ECS Fargate（手動・タイマー停止） | Cloudflared Quick Tunnel（Lambda / SNS 通知） | S3（`boto3` 同期・30 日自動削除） | 手動実行（`workflow_dispatch`） |

**本番は GCP 構成です。** AWS 構成は、必要なときだけ手動で起動して使う予備の構成です。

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

1. **Ingress コンテナ (`mail-viewer`)**: Spring Boot + Vite 静的アセット。Redis の起動完了を待って立ち上がります。
2. **サイドカーコンテナ (`redis`)**: GCS ボリュームマウント経由で `dump.rdb` を永続化します。

* **アクセス保護（Cloud Run 直接 IAP + カスタム OAuth クライアント）**: ロードバランサー不要（追加費用なし）で Cloud Run サービスに直接 IAP を有効化し、Google Auth Platform のカスタム OAuth クライアント（対象: 外部 / リダイレクト URI: `https://iap.googleapis.com/v1/oauth/clientIds/<CLIENT_ID>:handleRedirect`）および `roles/iap.httpsResourceAccessor` により、許可された Google アカウントのみがアプリへ到達できるよう保護しています。
* **コンテナイメージ保管**: Artifact Registry を使用し、クリーンアップポリシーで旧世代やタグなしイメージを自動削除して無料枠（`0.5 GB`）内に収めています。

### 2. AWS 構成（AWS ECS Fargate + Cloudflared Quick Tunnel）
[`terraform/aws/`](../terraform/aws/main.tf) および [`redis/`](../redis/entrypoint.sh) により、AWS ECS Fargate 上で単一タスク内に以下の 3 コンテナを同居させる軽量クラウド構成も提供しています。

1. **アプリコンテナ**（Spring Boot + Vite 静的アセット）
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

* **共通の流れ**: 起動時に保存先からスナップショットを復元し、終了時に保存して退避します。
* **GCP（Cloud Storage のマウント）**: 異常終了で失う範囲を減らすため、稼働中も定期的に退避します。書きかけのファイルを残さないよう、一時ファイルに書いてから置き換えます。Cloud Run の終了猶予（10 秒）内に終える必要があるため、アプリの終了を待つ時間は短くします。
* **AWS（S3）**: 最後の変更まで保存するため、アプリの終了を待ってから保存・アップロードします。
* **保持期限**: GCS のスナップショットは、30 日以上使わないと自動で削除されます。利用中は上書きのたびに期限が延びます。
* **メモリ不足時の追い出し（GCP / AWS 共通）**: `volatile-lru` を指定し、TTL 付きのキャッシュ類だけを対象にします。TTL のない振り分けルール（`mail:sort-rules:*`）は追い出されません。
* **セッションの保存先**: GCP は、0 台停止後もログインを保つため `SESSION_STORE_TYPE=redis` とします。暗号化したパスワードが GCS に残るため、鍵は Secret Manager で分けて管理します（AWS は `none`）。
* **永続化状態の確認**: 稼働中の Redis 接続状態・最終 RDB 保存日時・キー内訳は、認証済みセッションから `GET /api/debug/info`（アプリ内の「IMAPメールについて」モーダル）で確認できます。

---

## 6.4 CI/CD とコンテナビルド

### 1. CI とデプロイ

| 使うもの | 役割 | 使うとき |
| :--- | :--- | :--- |
| [`ci.yml`](../.github/workflows/ci.yml) | PR の検査 | PR を作ると自動で動く |
| [`deploy-gcp.sh`](../deploy-gcp.sh) | 検査と GCP へのデプロイ | 普段のデプロイ（手元の PC から） |
| [`gcp-ci-deploy.yml`](../.github/workflows/gcp-ci-deploy.yml) | 検査と GCP へのデプロイ | 手元の PC を使えないとき |
| `aws-*.yml` | AWS 構成のビルド・起動・停止 | AWS 構成を使うとき |

* **フロントエンドの検査と E2E は同じジョブにする**: GitHub Actions の無料枠はジョブごとに分単位で切り上げて数えられ、分けると同じビルドも二重になるため。
* **非公開リポジトリでは、`main` への push で CI を動かさない**: 無料枠を節約するため。公開リポジトリは無料なので、push でも動かし、脆弱性検査も行う。
* **GitHub Actions からデプロイする前に、PR の CI が通っていることを確認する**: デプロイ用ワークフローは E2E と OpenAPI の整合チェックを行わないため。`deploy-gcp.sh` はどちらも行う。
* **`redis/` を変更したときは、GitHub Actions の実行時に Redis も対象に選ぶ**: 変更の有無を自動で判定しないため。`deploy-gcp.sh` は自動で判定する。
* **検査やデプロイの手順を変えるときは、`gcp-ci-deploy.yml` と `deploy-gcp.sh` の両方を直す**: どちらからでも同じ基準で本番へ反映するため。
* **GitHub Actions に GCP の鍵を置かない**: 漏えいを防ぐため、Workload Identity Federation で認証し、`main` ブランチからの実行だけを許可する。許可するリポジトリは `terraform.tfvars` の `github_repo` で指定する。

### 2. コンテナイメージ
* **本番用の [`Dockerfile.app`](../.github/docker/Dockerfile.app) を、汎用の [`Dockerfile`](../Dockerfile) と分ける**: 検査済みの JAR をそのまま入れ、イメージの中で再びビルドしないため。
