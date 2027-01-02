# Mail Viewer ドキュメント

本ディレクトリでは、Mail Viewer の設計および仕様を機能・関心事ごとに分割して記録しています。番号付きの 1〜6 がシステム全体の基本設計（上から順に読む構成）、無番号が個別機能・テーマ別の別冊です。

---

## 📚 ドキュメント構成一覧

### 基本設計（1〜6）

システム全体の構成・API・セキュリティ・UI・ディレクトリ・インフラを順に定義しています。

| ドキュメント | 対象領域 | 主な内容 |
| :--- | :--- | :--- |
| **[1. 全体アーキテクチャ設計 (ARCHITECTURE.md)](./ARCHITECTURE.md)** | バックエンド中心 / 全体境界 | 全体構成と技術の選定理由、キャッシュ・接続プール・メール移動などの設計理由 |
| **[2. REST API 仕様書 (API_SPECIFICATION.md)](./API_SPECIFICATION.md)** | バックエンド（API契約） | `openapi.json` に表れない動作・制約・値の意味、SSE のイベント、エラーの扱い |
| **[3. セキュリティ・認証設計 (SECURITY_DESIGN.md)](./SECURITY_DESIGN.md)** | バックエンド / フロントエンド | 送信ドメイン認証の判定、メール本文の無害化と隔離、リンク確認、セッション保護 |
| **[4. UI・画面仕様書 (UI_SPECIFICATION.md)](./UI_SPECIFICATION.md)** | フロントエンド | PC 版・スマホ版の操作ルールと表示条件、その理由 |
| **[5. リポジトリ・ディレクトリ構成仕様 (DIRECTORY_STRUCTURE.md)](./DIRECTORY_STRUCTURE.md)** | アプリ全体（構成） | 各ディレクトリの責務と配置ルール、生成ファイルの扱い |
| **[6. インフラ・デプロイ構成仕様 (INFRASTRUCTURE.md)](./INFRASTRUCTURE.md)** | インフラ / CI/CD | GCP・AWS の構成と割り切り、Redis の永続化、デプロイのルール |

### 個別機能・テーマ別（別冊）

オプション機能の詳細や他プロジェクトとの比較・横展開を目的とした独立ドキュメントです。

| ドキュメント | 対象領域 | 主な内容 |
| :--- | :--- | :--- |
| **[OIDC Full BFF + IMAP 認証フロー (OIDC_BFF_AUTH_FLOW.md)](./OIDC_BFF_AUTH_FLOW.md)** | 認証 / セッション | OIDC ログインの流れ、メールアカウントの自動復元、ログアウトの扱い |
| **[AI メール診断機能 設計・仕様書 (AI_ANALYSIS_DESIGN.md)](./AI_ANALYSIS_DESIGN.md)** | AI 診断（バックエンド / UI） | 採点の方針、外部 AI へ送る条件、キャッシュの扱い |
| **[サプライチェーン攻撃対策まとめ (SUPPLY_CHAIN_SECURITY.md)](./SUPPLY_CHAIN_SECURITY.md)** | 依存関係 / CI/CD | 依存関係やビルドを守る対策と、更新時のルール |

---

## 🚀 クイックスタート

動作要件・ビルド・起動・テストの手順は、[ルートの README.md](../README.md#-クイックスタート) を参照してください。
