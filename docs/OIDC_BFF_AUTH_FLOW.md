# RFC 10017 OIDC Full BFF + IMAP 認証フロー

本ドキュメントでは、Keycloak 等の OIDC IdP を用いた **RFC 10017 準拠の Full BFF パターン（PKCE S256 付き認可コードフロー）**、**暗号化 Vault による IMAP 資格情報の自動復元**、**トークン自動リフレッシュ**、および **OIDC Back-Channel Logout** のシーケンスをまとめます。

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
    BFF->>Redis: 13. セッション保存 & Vault (mail:vault:keycloak:{sub}) に ID/PW を一括暗号化保存 (TTL 30日)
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
    BFF->>Redis: 7. mail:vault:keycloak:{sub} を取得 (TTL を 30日に延長)
    Redis-->>BFF: 暗号化済み IMAP 資格情報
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
        BFF->>BFF: JWKS (RSA署名・鍵ローテ対応) & iss / aud / exp / sid / sub 検証
        BFF->>Redis: セッションを即時削除
        User->>BFF: 次の API リクエスト
        BFF-->>User: 即座に 401 Unauthorized
    end

    opt アプリからログアウト時 (RP-Initiated Logout / トークン失効)
        User->>BFF: POST /api/logout
        BFF->>KC: Refresh / Access Token 失効 (revocation_endpoint)
        BFF->>Redis: セッション削除
        BFF-->>User: 200 OK (logoutRedirectUrl: end_session_endpoint + id_token_hint)
        User->>KC: IdP セッションもログアウト → / へリダイレクト
    end
```

> [!NOTE]
> **Google OIDC (`google-app`) を `APP_LOGIN` に使う場合**: Back-Channel Logout と RP-Initiated Logout (`endSessionUri`) は Google が非対応のため実行されず、ログアウト時はトークン失効（`revocation_endpoint`）とアプリセッション削除のみ行われます。

---

## 資格情報・トークンの保管場所と有効期限

| データ種別 | 保管場所 | 暗号化方式 | 有効期限（TTL） | ブラウザへの露出 |
| :--- | :--- | :--- | :--- | :--- |
| **IdP パスワード**（Keycloak / Google 等） | IdP のみ | IdP 管理 | — | IdP ログイン画面のみ（BFF には届かない） |
| **OIDC Access / Refresh / ID Token** | Redis セッション (`APP_OIDC_USER`) | AES-256-GCM | セッション寿命（アイドル 6h / 最長 24h） | **なし**（サーバー側のみ） |
| **IMAP 資格情報**（Vault） | Redis (`mail:vault:{provider}:{sub}`) | AES-256-GCM（ID・PW を一括暗号化） | スライディング 30 日（`app.vault.ttl`） | **なし**（初回登録時のみ送信、以後サーバー側のみ） |
| **ブラウザセッション識別子** | ブラウザ Cookie | ランダムセッション ID | `HttpOnly`, `SameSite=Lax` | Cookie のみ（JS からは参照不可） |
