# 5. リポジトリ・ディレクトリ構成仕様 (DIRECTORY_STRUCTURE.md)

本ドキュメントでは、本リポジトリのディレクトリ構造と、各ディレクトリの責務・配置ルールを定義します。

個々のファイルの説明はここには書きません（ファイルの追加・改名で古くなるため）。本ドキュメントを更新するのは、ディレクトリの追加・削除や責務の変更があったときだけです。各層の設計や責務境界の詳細は [ARCHITECTURE.md](./ARCHITECTURE.md)・[UI_SPECIFICATION.md](./UI_SPECIFICATION.md)・[SECURITY_DESIGN.md](./SECURITY_DESIGN.md) を参照してください。

---

## 5.1 全体ディレクトリツリー

```text
mail-viewer/
├── docs/                      # 設計書・仕様書（一覧は docs/README.md）
│   └── test-samples/          # 検証用サンプル EML（XSS・なりすまし・不正な MIME など）
├── src/                       # バックエンド（Kotlin / Spring Boot）
│   ├── main/kotlin/com/example/mailapp/
│   │   ├── client/            # プロトコル非依存のメール操作インターフェースと共通例外
│   │   ├── config/            # Spring の構成クラスと設定プロパティのバインド
│   │   ├── controller/        # 機能別 REST API と共通例外ハンドリング
│   │   ├── dto/               # API・セッション・キャッシュで受け渡すデータクラス
│   │   ├── security/          # 認証フィルター・Origin 検証・試行制限・セッション暗号化
│   │   └── service/           # 業務ロジック（IMAP / SMTP / MIME 解析 / ドメイン認証 / OAuth / 振り分け）
│   │       ├── ai/            # AI メール診断（プロバイダ抽象化と Gemini / Vertex AI 実装）
│   │       └── cache/         # キャッシュ・永続化（インターフェースと InMemory / Redis 実装）
│   ├── main/resources/        # application.properties（環境変数と既定値の対応）
│   │   └── static/            # フロントエンドのビルド成果物（Git 管理外）
│   └── test/kotlin/com/example/mailapp/  # 単体・結合テスト（main と同じパッケージ構成）
│       ├── actuator/          # ヘルスチェックのテスト
│       └── openapi/           # OpenAPI スキーマの検証と frontend/openapi.json の出力
├── frontend/                  # フロントエンド（Vite MPA / React / TypeScript）
│   ├── e2e/                   # Playwright E2E テストと API モック
│   ├── mobile/                # スマホ版の HTML エントリ（PC 版は frontend/index.html）
│   ├── public/                # PWA マニフェスト・Service Worker・アイコン
│   └── src/                   # ユニットテスト（*.test.ts / *.test.tsx）は対象ファイルの隣に置く
│       ├── api/               # 生成型・通信クライアント・API 関数・TanStack Query 定義
│       ├── components/        # PC 版・スマホ版の共通 UI（スタイルは隣の *.module.css）
│       │   ├── auth/          # ログイン画面・認証状態による表示の切り替え
│       │   ├── common/        # 汎用部品（メニュー・モーダル・トースト・アイコン）
│       │   ├── mail/          # メールの検索・一覧・詳細表示
│       │   ├── menu/          # アカウント・フォルダー・右クリックなどの各メニュー
│       │   └── modals/        # 機能別のモーダル
│       ├── entries/           # PC 版・スマホ版の React マウントエントリ
│       ├── hooks/             # 画面状態・メール操作のカスタムフック
│       ├── pages/             # PC 版・スマホ版のページコンテナ
│       ├── styles/            # 全画面共通のグローバル CSS とテーマ変数
│       ├── test/              # Vitest のセットアップ
│       ├── types/             # 生成型のエイリアスと UI 向けの型
│       └── utils/             # React に依存しない整形・変換・解析処理
├── gradle/                    # Gradle Wrapper と依存関係の検証メタデータ
├── keycloak/                  # ローカル OIDC 検証用の Realm 定義と起動スクリプト
├── redis/                     # Redis サイドカーのコンテナ定義
├── terraform/                 # インフラ定義（aws/ と gcp/。詳細は INFRASTRUCTURE.md）
└── .github/                   # GitHub Actions・Dependabot・CI 用 Dockerfile
```

---

## 5.2 生成ファイルと配置ルール

### 生成物（手で編集しない）
次の 2 ファイルは自動生成されるため、手で編集せず変更時に再生成してコミットします（CI がズレを検出します）。`src/main/resources/static/` はビルド出力のため Git 管理外です。

| ファイル | 生成コマンド | 生成元 |
| :--- | :--- | :--- |
| `frontend/openapi.json` | `./gradlew generateOpenApiSpec` | Controller / DTO |
| `frontend/src/api/schema.d.ts` | `npm run generate:api`（`frontend/` で実行） | `frontend/openapi.json` |

### 配置ルール
* **テスト**: バックエンドは `src/test/` に `main` と同じパッケージ構成で置きます。フロントエンドのユニットテスト（`*.test.ts` / `*.test.tsx`）は対象ファイルと同じディレクトリに、Playwright E2E テストは `frontend/e2e/` に置きます。
* **スタイル**: 部品固有のスタイルは部品と同じ場所の `部品名.module.css` に置き、`frontend/src/styles/` へ新しい部品固有クラスを追加しません。`global` レイヤーの優先順位や `style` 属性の制約など詳細は [ARCHITECTURE.md 1.12](./ARCHITECTURE.md) を参照してください。
* **キャッシュ・永続化**: `service/cache/` にインターフェース・`InMemory*`・`Redis*` の 3 点を揃え、`cache.type` で切り替えます。
