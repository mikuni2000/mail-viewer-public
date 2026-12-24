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
| **フロントエンド (npm)** | インストール挙動 | `npm ci \|\| npm install` のフォールバックを廃止し `npm ci` のみに厳格化（`package-lock.json` と `integrity` ハッシュを強制） | `Dockerfile`, `.github/workflows/*.yml` |
| **バックエンド (Gradle)** | JAR / POM / Kotlin コンパイラ依存 | `verification-metadata.xml` による全依存アーティファクトの SHA-256 検証 | `gradle/verification-metadata.xml`, `Dockerfile` |
| **ビルドツール** | Gradle 配布 ZIP | Dockerfile 内での `gradle-9.9.4-bin.zip` ダウンロード時に `sha256sum -c` で公式ハッシュを検証 | `Dockerfile` |
| **コンテナイメージ** | Node / JDK / JRE / Redis / Keycloak | `:latest` や `:22-alpine` 等の浮動タグを廃止し、7 日以上前に公開されたパッチタグ＋`@sha256:...` ダイジェストで固定 | `Dockerfile`, `.github/docker/Dockerfile.app`, `redis/Dockerfile`, `run.sh`, `keycloak/start-keycloak.sh` |
| **CI/CD (GitHub Actions)** | 外部 Action (`uses:`) | `@v4` 等のタグ参照を廃止し、公開 7 日以上前のリリースに対応する 40 桁コミット SHA＋バージョンコメントで固定 | `.github/workflows/gcp-ci-deploy.yml`, `.github/workflows/aws-ci.yml`, `.github/workflows/aws-ecs-start.yml`, `.github/workflows/aws-ecs-stop.yml` |
| **脆弱性検査 (CI)** | 依存関係全般 | Trivy (`aquasecurity/trivy-action`) で `CRITICAL`/`HIGH`（修正版あり）を検知時に `exit-code: '1'` でデプロイを自動停止 | `.github/workflows/gcp-ci-deploy.yml`, `.github/workflows/aws-ci.yml` |
| **構成可視化 (SBOM)** | アプリ構成部品 | Trivy で CycloneDX SBOM (`sbom.cdx.json`) を生成し、GitHub Actions Artifact に 30 日間保存 | `.github/workflows/gcp-ci-deploy.yml`, `.github/workflows/aws-ci.yml` |
| **ランタイム分離** | 本番コンテナ | マルチステージビルド（JRE のみ搭載）＋非 root ユーザー（`appuser`）実行＋`${{ github.sha }}` タグによるデプロイ追跡 | `Dockerfile`, `.github/docker/Dockerfile.app`, `.github/workflows/gcp-ci-deploy.yml` |

---

## 3. 各対策の詳細と運用ポイント

### 3.1 公開後 7 日間のクールダウン
- **Dependabot**（`.github/dependabot.yml`）:
  `npm`（`/frontend`）・`gradle`（`/`）・`docker`（`/` および `/redis`）・`github-actions`（`/`）に対して週次チェック＋`cooldown: { default-days: 7 }` を設定しています。
- **npm**（`frontend/.npmrc`）:
  `min-release-age=7` を設定しており、手動で `npm install <pkg>` 等を実行した際も公開 7 日未満のバージョンが選ばれにくくなります（npm 12 系等で有効）。

### 3.2 ダイジェスト・SHA・チェックサム固定
- **Docker ベースイメージ**:
  タグ名だけを指定するとレジストリ側でタグが上書きされた際に別イメージを取得してしまうため、`tag@sha256:...` 形式で固定しています。
  - `node:22.23.5-alpine`
  - `eclipse-temurin:25.0.5_8-jdk`
  - `eclipse-temurin:25.0.5.1_2-jre-alpine`
  - `redis:7.4.12-alpine`
  - `quay.io/keycloak/keycloak:26.0`（ローカル開発用）
- **Gradle 依存検証**（`gradle/verification-metadata.xml`）:
  新しい依存ライブラリを追加・更新した際は、`gradle --write-verification-metadata sha256 dependencies` 等でメタデータを更新する必要があります。
- **GitHub Actions**:
  全ワークフローの `uses:` を 40 桁のフルコミット SHA で固定しています。後ろに `# v7.0.1` のようにバージョンコメントを残しているため、Dependabot が次期更新 PR を自動作成できます。

### 3.3 脆弱性スキャンと SBOM
- **Trivy スキャン**:
  `severity: 'CRITICAL,HIGH'` かつ `ignore-unfixed: true` とし、修正版が存在しない CVE による不要なビルド停止を避けつつ、対応可能な重大脆弱性は `exit-code: '1'` で確実にブロックします。
- **CycloneDX SBOM**:
  ビルドごとに `sbom.cdx.json` を Artifact として保存しているため、新たな脆弱性（Log4Shell のようなゼロデイ）が後日公表された際にも該当バージョンの混入有無を即座に照会できます。

---

## 4. 他プロジェクトとの比較用チェックポイント（未導入項目）

本プロジェクトではコスト対効果の観点から以下は未導入としています。他プロジェクトと比較する際の差分確認に利用してください。

- **コンテナイメージ署名・検証（Sigstore / Cosign）**: レジストリへプッシュするイメージへの暗号署名と、実行基盤側での署名検証（Cloud Run Binary Authorization 等）。
- **SLSA Provenance（来歴証明）生成**: ビルドが正規の CI ワークフローから生成されたことを示す来歴証明の付与。
- **Terraform プロバイダのロックファイル厳格管理**: `.terraform.lock.hcl` によるプロバイダハッシュ固定（インフラ変更頻度に応じて管理）。
