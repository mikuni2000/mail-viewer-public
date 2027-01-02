# mail-viewer プロジェクトルール

## 進め方・品質
- 変更箇所の周辺で重複・未使用コードを残さない。
- `docs/` の仕様書は必要なときだけ該当箇所を検索して参照する。ドキュメントの更新は自動で行わず、大きな仕様・構成変更時のみ更新要否を提案する。
- 文書には、コードや生成物（`openapi.json` など）を見れば分かること（ファイル一覧・項目の型・色や寸法・ライブラリの細かい版・変更の経緯）を書かず、理由・制約・ルールだけを書く。ただし、人が全体像をつかむための短い概要（役割・使い分け）は書いてよい。

## 検証コマンド
変更した範囲に応じて実行し、失敗を残したまま完了としない。
- バックエンド: `./gradlew test`
- フロントエンド（`frontend/` で実行）: `npm run lint` / `npm test` / `npm run build`
- E2E: `npm run build`（`frontend/`）→ `./gradlew bootJar` → `npm run test:e2e`（`frontend/`）。メニュー・モーダル・画面遷移を変えたときに実行する。

## 変更の型
- **API の追加・変更**: Controller / DTO を変更したら `./gradlew generateOpenApiSpec` と `frontend/` の `npm run generate:api` を実行し、`frontend/openapi.json`・`frontend/src/api/schema.d.ts` は手で編集せず一緒にコミットする。エンドポイントを追加したら `OpenApiSpecGenerationTest` の期待パスにも加える。
- **キャッシュ・永続化の追加**: `service/cache/` にインターフェース・`InMemory*`・`Redis*` の 3 点をそろえ、`cache.type` で切り替える。`CacheSwitchingTest` に切り替えの確認を加える。
- **依存の追加・更新**: 公開から 7 日以上たった版を選ぶ。Gradle は `./gradlew --write-verification-metadata sha256 dependencies` で `gradle/verification-metadata.xml` も更新する。

## UI・メール仕様
- 既存のボタン・メニュー・モーダル・テーマカラー・共通コンポーネントを再利用し、色のハードコードや冗長な装飾・件数表示を避ける。UI変更時は PC・スマホ両方の表示・操作性を考慮する（ブラウザ確認は指示時のみ）。
- IMAP の `SPECIAL-USE` 非対応フォールバックはアーカイブ以外で行わない。
- 実アカウントでログイン済みのブラウザ操作時は、指示がない限り削除・移動・アーカイブ・振り分け・送信・フラグ変更を行わない（閲覧に伴う既読化は可）。

## 開発環境ごとの進め方
- **ローカル / Remote Control**: 改修と検証が終わったら、指示を待たずに `./run.sh --build` でローカル本体をビルド・起動（再起動）する。`git commit` / `push` / マージ / PR 作成 / デプロイは指示時のみ行う。コミット先（`main` に直接か、作業ブランチを作るか）の指示がないときは、コミットする前にユーザーに確認する。
- **Remote Agents**: 作業ブランチ（`main` 以外）への `git commit` と `push` は区切りごとに確認なしで行う。`main` への直接 `commit` / `push` は禁止し、PR 作成・マージ・GCP デプロイは指示時のみ行う。

## ローカル起動・環境変数
- ビルド・実行は `./run.sh`（`--build`, `--keycloak`, `redis|in-memory`）を使う。秘密情報は `.env.local` で管理する。
