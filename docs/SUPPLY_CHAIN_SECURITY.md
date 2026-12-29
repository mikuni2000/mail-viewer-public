# サプライチェーン攻撃対策まとめ

本ドキュメントは、`mail-viewer` プロジェクトで実施しているソフトウェアサプライチェーン攻撃対策を整理したものです。他プロジェクトとの比較・横展開のリファレンスとして利用できるよう、レイヤー別に対策内容・設定箇所・目的をまとめています。

---

## 1. 基本方針

1. **公開直後の悪意ある更新を取り込まない（7日クールダウン）**
   乗っ取りやタイポスクワッティング等で公開された直後のパッケージを自動・手動の更新で取り込まないよう、公開から 7 日以上経過した版のみを採用する。
2. **取得物の完全性・再現性を検証する（固定＋ハッシュ検証）**
   浮動タグや曖昧なバージョン解決を排除し、SHA-256 ダイジェスト／コミット SHA／ロックファイル／チェックサム検証によって「ビルドのたびに中身が変わる」状態をなくす。
3. **CI で自動検査・可視化する（脆弱性スキャン＋SBOM）**
   既知の重大な脆弱性を含むビルドのデプロイを自動停止し、構成部品表（SBOM）を保存して後から影響調査できるようにする。
4. **実行環境を最小化する（マルチステージ＋非 root）**
   ビルドツールやソースコードを本番コンテナに残さず、最小権限ユーザーで実行する。

---

## 2. 対策一覧（比較用サマリー）

| レイヤー | 対象 | 対策内容 | 設定ファイル |
| :--- | :--- | :--- | :--- |
| **依存更新管理** | npm / Gradle / Docker / GitHub Actions | Dependabot に `cooldown: { default-days: 7 }` を設定し、公開 7 日未満の更新 PR を抑制 | `.github/dependabot.yml` |
| **フロントエンド (npm)** | Node.js パッケージ | `min-release-age=7` 設定（公開 7 日未満の解決を拒否） | `frontend/.npmrc` |
| **フロントエンド (npm)** | インストール挙動 | フォールバックなしの `npm ci` のみを使用し、`package-lock.json` と `integrity` ハッシュの検証を強制 | `Dockerfile`, `.github/workflows/*.yml` |
| **バックエンド (Gradle)** | JAR / POM / Kotlin コンパイラ依存 | `verification-metadata.xml` による全依存アーティファクトの SHA-256 検証 | `gradle/verification-metadata.xml`, `Dockerfile` |
| **ビルドツール** | Gradle 配布 ZIP | Dockerfile 内での Gradle 配布 ZIP のダウンロード時に `sha256sum -c` で公式ハッシュを検証 | `Dockerfile` |
| **ビルドツール** | Gradle Wrapper | `distributionSha256Sum` で配布 ZIP を検証し、GitHub Actions の `setup-gradle` で `gradle-wrapper.jar` をチェックサム検証 | `gradle/wrapper/gradle-wrapper.properties`, `.github/workflows/*.yml` |
| **コンテナイメージ** | Node / JDK / JRE / Redis / Keycloak / cloudflared | 浮動タグを使わず、公開 7 日以上前の版を `@sha256:...` ダイジェストで固定（Dockerfile・スクリプトは `tag@sha256:...`、ECS は `@sha256:...`＋版コメント） | `Dockerfile`, `.github/docker/Dockerfile.app`, `redis/Dockerfile`, `terraform/aws/main.tf`, `run.sh`, `keycloak/start-keycloak.sh` |
| **CI/CD (GitHub Actions)** | 外部 Action (`uses:`) | タグ参照を使わず、公開 7 日以上前のリリースに対応する 40 桁コミット SHA＋バージョンコメントで固定 | `.github/workflows/*.yml` |
| **脆弱性検査 (CI)** | npm / Gradle の依存関係 | Trivy（`fs` スキャン）で `CRITICAL`/`HIGH`（修正版あり）を検知時に `exit-code: '1'` でデプロイを自動停止 | `.github/workflows/gcp-ci-deploy.yml`, `.github/workflows/aws-ci.yml`, `.github/gradle/lockfile.init.gradle.kts` |
| **構成可視化 (SBOM)** | npm / Gradle の依存関係 | Trivy（`fs` スキャン）で CycloneDX SBOM（`sbom.cdx.json`）を生成し、GitHub Actions Artifact に 30 日間保存 | `.github/workflows/gcp-ci-deploy.yml`, `.github/workflows/aws-ci.yml`, `.github/gradle/lockfile.init.gradle.kts` |
| **ランタイム分離** | 本番コンテナ | マルチステージビルド（JRE のみ搭載）＋非 root ユーザー（`appuser`）実行＋`${{ github.sha }}` タグによるデプロイ追跡 | `Dockerfile`, `.github/docker/Dockerfile.app`, `.github/workflows/gcp-ci-deploy.yml` |

---

## 3. 各対策の詳細と運用ポイント

### 3.1 公開後 7 日間のクールダウン
- **Dependabot**（`.github/dependabot.yml`）:
  `npm`（`/frontend`）・`gradle`（`/`）・`docker`（`/` および `/redis`）・`github-actions`（`/`）に対して月次チェック＋`cooldown: { default-days: 7 }` を設定しています。
- **npm**（`frontend/.npmrc`）:
  `min-release-age=7` を設定しており、手動で `npm install` 等を実行した際も公開 7 日未満のバージョンを拒否します（未対応の古い npm では無視されるため対応版を使用する）。

### 3.2 ダイジェスト・SHA・チェックサム固定
- **Docker ベースイメージ**:
  タグ名だけの指定ではレジストリ側でタグが上書きされた際に別イメージを取得してしまうため、`tag@sha256:...` 形式（AWS ECS の `terraform/aws/main.tf` はタグ併用不可のため `@sha256:...`＋版コメント）で固定しています。Dependabot の自動更新対象は `/`（`Dockerfile`）と `/redis` のみのため、本番デプロイ用の `.github/docker/Dockerfile.app`・`terraform/aws/main.tf` やローカル用の `run.sh`・`keycloak/start-keycloak.sh`、`deploy-gcp.sh` の Trivy は更新時に手動で揃えます。
- **Gradle 依存検証**（`gradle/verification-metadata.xml`）:
  新しい依存ライブラリを追加・更新した際は、`./gradlew --write-verification-metadata sha256 dependencies` 等でメタデータを更新する必要があります。
- **Gradle のバージョン更新**:
  `Dockerfile` のバージョン・ハッシュと、`gradle-wrapper.properties` の `distributionUrl`・`distributionSha256Sum` を揃えて更新します（ワークフローは `./gradlew` を使うため自動で追従します）。
- **GitHub Actions**:
  全ワークフローの `uses:` を 40 桁のフルコミット SHA で固定し、末尾にバージョンコメントを併記することで、改ざん耐性と Dependabot による自動更新 PR 作成を両立しています。

### 3.3 脆弱性スキャンと SBOM
- **Trivy スキャン**:
  デプロイ用ワークフローでリポジトリ配下（`scan-type: 'fs'`）を検査します。`severity: 'CRITICAL,HIGH'` かつ `ignore-unfixed: true` とし、修正版が存在しない CVE による不要なビルド停止を避けつつ、対応可能な重大脆弱性は `exit-code: '1'` でブロックします。ビルド済みコンテナイメージの OS・JRE パッケージ層は対象外です。
- **バックエンド依存の検査方法**:
  Trivy は `gradle.lockfile` がないと Gradle 依存を検査せずに成功するため、本番 JAR に入る依存の一覧を CI 内で `gradle.lockfile` に書き出してから検査し、書き出せなければ失敗させます。JAR の直接検査は約 1 GB の Java DB の取得でデプロイが遅くなるため採用していません。lockfile は依存更新のたびに再生成が必要になるため、コミットしません。
- **CycloneDX SBOM**:
  ビルドごとに `sbom.cdx.json` を Artifact として保存しているため、新たな脆弱性が後日公表された際にも該当する npm パッケージ・Java / Kotlin ライブラリの混入有無を照会できます。

---

## 4. 他プロジェクトとの比較用チェックポイント（未導入項目）

本プロジェクトではコスト対効果の観点から以下は未導入としています。他プロジェクトと比較する際の差分確認に利用してください。

- **コンテナイメージ単位の脆弱性スキャン（OS・ランタイム層）**: ビルド済みコンテナイメージに対する Trivy の `image` スキャン（現在は依存関係の `fs` スキャンのみ実施）。
- **コンテナイメージ署名・検証（Sigstore / Cosign）**: レジストリへプッシュするイメージへの暗号署名と、実行基盤側での署名検証（Cloud Run Binary Authorization 等）。
- **SLSA Provenance（来歴証明）生成**: ビルドが正規の CI ワークフローから生成されたことを示す来歴証明の付与。
- **Terraform プロバイダのロックファイル厳格管理**: `.terraform.lock.hcl` によるプロバイダハッシュ固定（インフラ変更頻度に応じて管理）。
