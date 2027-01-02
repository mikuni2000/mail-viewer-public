# RFC 10017 OIDC Full BFF + IMAP 認証フロー

本ドキュメントでは、Keycloak 等の OIDC IdP を用いた **RFC 10017 準拠の Full BFF パターン（PKCE S256 付き認可コードフロー）**、**暗号化 Vault によるメールアカウント資格情報の自動復元**、**トークン自動リフレッシュ**、および **OIDC Back-Channel Logout** のシーケンスと制約をまとめます。JWT 署名検証やセッション保護の仕組みは [SECURITY_DESIGN.md 3.4](./SECURITY_DESIGN.md) も参照してください。

## ログイン方法の使い分け

| 方法 | 向いている場合 | 2 回目以降のログイン |
| :--- | :--- | :--- |
| メールアドレスとパスワード | 1 つのメールアカウントを手軽に使う | 毎回、メールのパスワードを入力する |
| Google（Gmail） | Gmail を、パスワードをこのアプリに渡さずに使う | Google で認証する |
| OIDC アプリログイン（Keycloak / Google） | 複数のメールアカウントをまとめて使う | アプリにログインすると、登録済みのメールアカウントも自動で復元される |

本書では、主に 3 つ目の OIDC アプリログインを扱います。

OAuth / OIDC プロバイダーは次の 2 つのロールで扱います。
* **`APP_LOGIN`**（Keycloak / Google OIDC 等）: アプリ自体へのログインと、暗号化 Vault によるメールアカウント自動復元。
* **`MAIL`**（Google Gmail XOAUTH2 等）: メールアカウント単体の接続・追加（`APP_LOGIN` 下で追加した場合は、そのトークンも Vault へ保存）。

---

## 1. 初回ログイン（OIDC ログイン + IMAP 初期登録）

```mermaid
sequenceDiagram
    actor User as ユーザー (ブラウザ)
    participant BFF as mail-viewer (Full BFF)
    participant KC as Keycloak (IdP)
    participant Redis as Redis (Session & Vault)
    participant IMAP as IMAP サーバー

    User->>BFF: 1. 「Keycloak (OIDC) でログイン」をクリック
    BFF-->>User: 2. Keycloak 認可画面へ 302 リダイレクト (PKCE S256)
    User->>KC: 3. Keycloak で認証 (ID/PW・パスキー・2FA)
    KC-->>User: 4. 認可コード付きでコールバックへリダイレクト

    User->>BFF: 5. GET /api/oauth2/callback/keycloak
    BFF->>KC: 6. トークン交換 & nonce 検証
    KC-->>BFF: ID Token (sub, sid) + Access / Refresh Token
    BFF->>Redis: 7. mail:vault:keycloak:{sub} を確認 → まだ存在しない (0件)
    BFF->>Redis: 8. セッション作成 (APP_OIDC_USER のみ保存)
    BFF-->>User: 9. / へ 302 リダイレクト (HttpOnly Cookie 発行)

    User->>BFF: 10. GET /api/status → appLoggedIn=true, loggedIn=false
    Note over User: 「メールアカウントを登録」画面を表示

    User->>BFF: 11. IMAP の ID/PW を送信 (POST /api/login)
    BFF->>IMAP: 12. IMAP 接続テスト (ID/PW)
    IMAP-->>BFF: 認証 OK
    BFF->>Redis: 13. セッション保存 & Vault (mail:vault:keycloak:{sub}) に一括暗号化保存 (スライディング TTL)
    BFF-->>User: 14. 登録完了 (受信トレイを表示)
```

---

## 2. 2回目以降のログイン（Vault 自動復元・リフレッシュ・Back-Channel Logout）

```mermaid
sequenceDiagram
    actor User as ユーザー (ブラウザ)
    participant BFF as mail-viewer (Full BFF)
    participant KC as Keycloak (IdP)
    participant Redis as Redis (Session & Vault)
    participant IMAP as IMAP サーバー

    User->>BFF: 1. 「Keycloak (OIDC) でログイン」をクリック
    BFF-->>User: 2. Keycloak 認可画面へ 302 リダイレクト (PKCE S256)
    User->>KC: 3. Keycloak で認証 (ログイン済みなら入力スキップ)
    KC-->>User: 4. 認可コード付きでコールバックへリダイレクト

    User->>BFF: 5. GET /api/oauth2/callback/keycloak
    BFF->>KC: 6. トークン交換 & nonce 検証
    KC-->>BFF: ID Token (sub, sid) + Access / Refresh Token
    BFF->>Redis: 7. mail:vault:keycloak:{sub} を取得 (スライディング TTL を延長)
    Redis-->>BFF: 暗号化済みメールアカウント資格情報
    BFF->>Redis: 8. セッション作成 & 暗号化トークン・Vault展開
    BFF-->>User: 9. / へ 302 リダイレクト (HttpOnly Cookie 発行)

    User->>BFF: 10. GET /api/status / /api/folders
    opt Access Token 期限切れ時
        BFF->>KC: Refresh Token で Access Token 自動更新
        KC-->>BFF: 新しい Access / Refresh Token
    end
    BFF->>IMAP: 11. 復号した IMAP ID/PW で IMAPS 接続

    alt IMAP 認証成功 (通常時)
        IMAP-->>BFF: フォルダー・メール一覧
        BFF-->>User: そのまま受信トレイを表示
    else IMAP 認証失敗 (IMAP 側でパスワード変更後など)
        IMAP-->>BFF: AuthenticationFailedException
        BFF-->>User: HTTP 401 Unauthorized
        User->>BFF: 12. 新しい IMAP PW を再登録 (POST /api/login)
        BFF->>Redis: セッション & Vault を新 PW で上書き更新
        BFF-->>User: 受信トレイを表示
    end

    opt Keycloak 側で強制ログアウト / PW 変更時 (Back-Channel Logout)
        KC->>BFF: POST /api/oauth2/backchannel-logout/keycloak (logout_token)
        BFF->>BFF: JWKS 署名検証 (RS/ES/PS・鍵ローテ対応) & iss / aud / exp / sid / sub 検証
        BFF->>Redis: セッションを即時削除
        User->>BFF: 次の API リクエスト
        BFF-->>User: 即座に 401 Unauthorized
    end

    opt アプリからログアウト時 (RP-Initiated Logout / トークン失効)
        User->>BFF: POST /api/logout
        BFF->>KC: Refresh Token (なければ Access Token) を失効 (revocation_endpoint)
        BFF->>Redis: セッション削除
        BFF-->>User: 200 OK (logoutRedirectUrl: end_session_endpoint + id_token_hint)
        User->>KC: IdP セッションもログアウト → / へリダイレクト
    end
```

> [!NOTE]
> **Google OIDC (`google-app`) を `APP_LOGIN` に使う場合**: Back-Channel Logout と RP-Initiated Logout (`endSessionUri`) は Google が非対応のため実行されず、ログアウト時はトークン失効（`revocation_endpoint`）とアプリセッション削除のみ行われます。

---

## 3. トークン更新とログアウト時の扱い

* **一時的な障害**（接続不能・`5xx` など）: ログイン状態を維持します。期限切れで更新できないメールアカウントの API だけが `503` を返します。
* **認証サーバーによる拒否**: 再ログインが必要です。メールアカウントのトークンが拒否された場合、アプリログインは維持します。`invalid_grant` で拒否された場合は Vault からも該当アカウントを取り除きます（別端末の再ログインで新しいトークンへ更新済みなら残します）。
* **`APP_LOGIN` でリフレッシュトークンが未発行のとき**（Google の 2 回目以降のログインなど）: アクセストークン期限で強制ログアウトせず、セッション寿命（アイドル／最長有効期限）で維持します。
* **既知の制限**: 更新のたびにリフレッシュトークンが変わるプロバイダーでは、更新が同時に走ると再ログインが必要になる場合があります。
* **ログアウト時の Vault 保護**: Vault に保存しているメールアカウントのトークンは、次回の自動復元に使うため失効させません。

---

## 資格情報・トークンの保管場所と有効期限

| データ種別 | 保管場所 | 暗号化方式 | 有効期限（TTL） | ブラウザへの露出 |
| :--- | :--- | :--- | :--- | :--- |
| **IdP パスワード**（Keycloak / Google 等） | IdP のみ | IdP 管理 | — | IdP ログイン画面のみ（BFF には届かない） |
| **OIDC Access / Refresh / ID Token** | Redis セッション（`SESSION_STORE_TYPE=none` ではインメモリ、`APP_OIDC_USER`） | AES-256-GCM | セッション寿命（既定値は `application.properties`） | **なし**（サーバー側のみ） |
| **メールアカウント資格情報**（Vault） | Redis（`CACHE_TYPE=redis` 時、`mail:vault:{provider}:{sub}`。`CACHE_TYPE=in-memory` ではインメモリ） | AES-256-GCM（IMAP ID/PW・OAuth トークンを一括暗号化） | スライディング（`app.vault.ttl`、インメモリ時は再起動で消失） | **なし**（初回登録時のみ送信、以後サーバー側のみ） |
| **ブラウザセッション識別子** | ブラウザ Cookie | ランダムセッション ID | Cookie 最大保持期間（既定値は `application.properties`） | `HttpOnly`, `SameSite=Lax`（本番は `Secure`、JS からは参照不可） |
