# IMAP メールビューア ドキュメント

本ディレクトリでは、IMAP メールビューア システムの設計および仕様を機能・関心事ごとに分割して記録しています。番号付きの 1〜6 がシステム全体の基本設計（上から順に読む構成）、無番号が個別機能・テーマ別の別冊です。

---

## 📚 ドキュメント構成一覧

### 基本設計（1〜6）

システム全体の構成・API・セキュリティ・UI・ディレクトリ・インフラを順に定義しています。

| ドキュメント | 対象領域 | 主な内容 |
| :--- | :--- | :--- |
| **[1. 全体アーキテクチャ設計 (ARCHITECTURE.md)](./ARCHITECTURE.md)** | バックエンド中心 / 全体境界 | システム全体概要、構成図、技術スタック選定理由、Spring Boot ＋ Vite MPA 統合構成、機能別コントローラ・細粒度 MailClient・Spring Security・OpenAPI/TanStack Query 連携、ハイブリッドキャッシュ・コンテナ化設計、RFC 6851 MOVE 統一パイプライン、SMTPS 465 SSL メール送信・下書き保存設計 |
| **[2. REST API 仕様書 (API_SPECIFICATION.md)](./API_SPECIFICATION.md)** | バックエンド（API契約） | OpenAPI 3.1 スキーマ自動生成（`frontend/openapi.json`）、全エンドポイント一覧、OpenAPI に表れない動作制約・SSE イベント定義・エラーハンドリング仕様、Actuator 死活監視、CORS 運用ルール |
| **[3. セキュリティ・認証設計 (SECURITY_DESIGN.md)](./SECURITY_DESIGN.md)** | バックエンド / フロントエンド | 受信側サーバー検証済み送信ドメイン認証（SPF / DKIM / DMARC / BIMI）の解析アルゴリズム、HTML・テキストメールのサニタイズと iframe 隔離表示（XSS 対策）、外部リンク確認ダイアログ＆新規取得ドメイン（RDAP/WHOIS）警告、Spring Security（Deny-by-Default / ヘッダー / CORS / Origin / `NimbusJwtDecoder`）・セッション保護 |
| **[4. UI・画面仕様書 (UI_SPECIFICATION.md)](./UI_SPECIFICATION.md)** | フロントエンド | PC 版・スマホ版の操作ルールと設計理由、送信ドメイン認証・外部画像遮断・リンク確認、確認・結果表示、定期確認・新着通知、ログアウト・ブラウザ保存制約、振り分け設定、通信タイムアウト、開発・運用補助機能の扱い |
| **[5. リポジトリ・ディレクトリ構成仕様 (DIRECTORY_STRUCTURE.md)](./DIRECTORY_STRUCTURE.md)** | アプリ全体（構成） | ディレクトリツリーと各ディレクトリの責務、生成ファイル・配置ルール |
| **[6. インフラ・デプロイ構成仕様 (INFRASTRUCTURE.md)](./INFRASTRUCTURE.md)** | インフラ / CI/CD | GCP（Cloud Run / GCS / IAP / WIF）および AWS（ECS Fargate / ALB / S3 / Lambda / Cloudflared Quick Tunnel）インフラ構成、Redis サイドカー永続化、GitHub Actions CI/CD ワークフロー |

### 個別機能・テーマ別（別冊）

オプション機能の詳細や他プロジェクトとの比較・横展開を目的とした独立ドキュメントです。

| ドキュメント | 対象領域 | 主な内容 |
| :--- | :--- | :--- |
| **[OIDC Full BFF + IMAP 認証フロー (OIDC_BFF_AUTH_FLOW.md)](./OIDC_BFF_AUTH_FLOW.md)** | 認証 / セッション | RFC 10017 準拠 OIDC Full BFF（PKCE S256）、暗号化 Vault（`cache.type` 切り替え）による IMAP 資格情報復元、トークン自動リフレッシュ、Back-Channel / RP-Initiated Logout |
| **[AI メール診断機能 設計・仕様書 (AI_ANALYSIS_DESIGN.md)](./AI_ANALYSIS_DESIGN.md)** | AI 診断（バックエンド / UI） | フィッシング危険度・配信品質の判定方針、プロバイダ抽象化（Gemini / Vertex AI）、オンデマンド実行とキャッシュ設計、UI 換算・タイムアウト制約 |
| **[サプライチェーン攻撃対策まとめ (SUPPLY_CHAIN_SECURITY.md)](./SUPPLY_CHAIN_SECURITY.md)** | 依存関係 / CI/CD | ソフトウェアサプライチェーン攻撃対策の内容・設定箇所・目的 |

---

## 🚀 クイックスタート

動作要件・ビルド・起動・テストの手順は、[ルートの README.md](../README.md#-クイックスタート) を参照してください。
