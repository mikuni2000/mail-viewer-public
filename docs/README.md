# IMAP メールビューア ドキュメント

本ディレクトリでは、IMAP メールビューア システムの設計および仕様を機能・関心事ごとに分割して記録しています。

---

## 📚 ドキュメント構成一覧

| ドキュメント | 対象領域 | 主な内容 |
| :--- | :--- | :--- |
| **[1. 全体アーキテクチャ設計 (ARCHITECTURE.md)](./ARCHITECTURE.md)** | バックエンド中心 / 全体境界 | システム全体概要、構成図、技術スタック選定理由、Spring Boot ＋ Next.js 統合構成、ハイブリッドキャッシュ（インメモリ/Redis切替）・コンテナ化設計、RFC 6851 MOVE 統一パイプライン、SMTPS 465 SSL メール送信・下書き保存設計、バックエンド／フロントエンド責務境界 |
| **[2. REST API 仕様書 (API_SPECIFICATION.md)](./API_SPECIFICATION.md)** | バックエンド（API契約） | 全エンドポイント（`/api/status`, `/api/debug/info`, `/api/login`, `/api/folders`, `/api/folders/append-eml`, `/api/messages`, `/api/messages/{uid}/eml`, `/api/messages/send`, `/api/messages/drafts`, `/api/sort-rules`, `/api/domain-info`, `/api/quota` 等）、Actuator死活監視（`/actuator/health`）、CORS許可仕様、入力・出力・ステータスコード |
| **[3. セキュリティ・認証設計 (SECURITY_DESIGN.md)](./SECURITY_DESIGN.md)** | バックエンド / フロントエンド | 受信側サーバー検証済み送信ドメイン認証（SPF / DKIM / DMARC / BIMI）の解析アルゴリズム、HTMLメールのサニタイズ（XSS対策）、外部リンク確認ダイアログ＆新規取得ドメイン（RDAP/WHOIS）警告、セッション・通信セキュリティ |
| **[4. UI・画面仕様書 (UI_SPECIFICATION.md)](./UI_SPECIFICATION.md)** | フロントエンド | PC版（3モード切替）とスマホ版（1画面階層遷移・プルダウンリフレッシュ）のレイアウト比較、画面遷移フロー、メール作成・返信モーダル、詳細アクションメニュー、50件ページネーション、URL・TITLE設計方針 |
| **[5. ディレクトリ構成仕様 (DIRECTORY_STRUCTURE.md)](./DIRECTORY_STRUCTURE.md)** | アプリ全体（構成） | アプリケーション全体のディレクトリツリー、各ファイル群の役割、レイヤー別の責務と設計ポイント |
| **[6. インフラ・デプロイ構成仕様 (INFRASTRUCTURE.md)](./INFRASTRUCTURE.md)** | インフラ / CI/CD | GCP（Cloud Run / GCS / IAP / WIF）および AWS（ECS Fargate / ALB / S3 / Lambda / Cloudflared Quick Tunnel）インフラ構成、Redis サイドカー永続化、GitHub Actions CI/CD ワークフロー |
| **[OIDC Full BFF + IMAP 認証フロー (OIDC_BFF_AUTH_FLOW.md)](./OIDC_BFF_AUTH_FLOW.md)** | 認証 / セッション | RFC 10017 準拠 OIDC Full BFF（PKCE S256）、暗号化 Vault（`mail:vault:{provider}:{sub}`）による IMAP 資格情報復元、トークン自動リフレッシュ、Back-Channel / RP-Initiated Logout |
| **[AI メール診断機能 設計・仕様書 (AI_ANALYSIS_DESIGN.md)](./AI_ANALYSIS_DESIGN.md)** | AI 診断（バックエンド / UI） | フィッシング危険度・配信品質評価ルーブリック、プロバイダ抽象化（Gemini / Vertex AI）、メール単位キャッシュ、API・モーダル・プロンプトプレビュー設計 |

---

## 🚀 クイックスタート

### 開発環境要件
* **Java**: OpenJDK 25 LTS
* **ビルドツール**: Gradle 9.1（Wrapper `./gradlew` 同梱）
* **Node.js**: v18+（フロントエンドビルド時）

### アプリケーションのビルドと起動
本システムは Next.js 静的エクスポート成果物を Spring Boot（ポート 8080）が直接配信する構成となっているため、**ターミナル1つ** で動作します。

```bash
# 1. フロントエンドのビルド（静的HTML/JSの生成）
cd frontend
npm run build
cd ..

# 2. Spring Boot の起動
./gradlew bootRun
```

起動後、ブラウザで以下のURLにアクセスします。
* **PC版画面**: `http://localhost:8080/`
* **スマホ専用画面**: `http://localhost:8080/mobile/`

