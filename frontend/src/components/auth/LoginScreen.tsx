import React from 'react';
import { AppUserInfo, OAuthProviderInfo } from '../../types/mail';
import styles from './LoginScreen.module.css';

export interface LoginScreenProps {
  usernameInput: string;
  setUsernameInput: (value: string) => void;
  passwordInput: string;
  setPasswordInput: (value: string) => void;
  loginLoading: boolean;
  loginError: string;
  handleLogin: (e: React.FormEvent) => void;
  oauthProviders?: OAuthProviderInfo[];
  onOAuthLogin?: (providerId: string) => void;
  appLoggedIn?: boolean;
  appUser?: AppUserInfo | null;
  onLogout?: () => void;
}

export function LoginScreen({
  usernameInput,
  setUsernameInput,
  passwordInput,
  setPasswordInput,
  loginLoading,
  loginError,
  handleLogin,
  oauthProviders = [],
  onOAuthLogin,
  appLoggedIn = false,
  appUser = null,
  onLogout,
}: LoginScreenProps) {
  const visibleOAuthProviders = appLoggedIn
    ? oauthProviders.filter((p) => p.role !== 'APP_LOGIN')
    : oauthProviders;

  return (
    <div className="login-screen-wrapper">
      <section className="login-card">
        {appLoggedIn && appUser && (
          <div className={styles.appUser}>
            <span>
              <strong>{appUser.displayName}</strong> でログイン中
            </span>
            {onLogout && (
              <button
                type="button"
                onClick={onLogout}
                className={styles.logoutButton}
              >
                ログアウト
              </button>
            )}
          </div>
        )}

        <h2>{appLoggedIn ? 'メールアカウントを登録' : 'メールサーバーに接続'}</h2>
        <p className="subtitle">
          {appLoggedIn
            ? '初回のみメールアカウントを登録してください（暗号化して保存され、次回から入力不要になります）'
            : 'IMAPサーバーにログインします'}
        </p>

        {loginError && <div className="alert-error">{loginError}</div>}

        <form onSubmit={handleLogin}>
          <div className="form-group">
            <label htmlFor="login-username">メールアドレス / ユーザー名</label>
            <input
              type="text"
              id="login-username"
              required
              autoComplete="username"
              placeholder="user@example.com"
              value={usernameInput}
              onChange={(e) => setUsernameInput(e.target.value)}
            />
          </div>

          <div className="form-group">
            <label htmlFor="login-password">パスワード</label>
            <input
              type="password"
              id="login-password"
              required
              autoComplete="current-password"
              placeholder="••••••••"
              value={passwordInput}
              onChange={(e) => setPasswordInput(e.target.value)}
            />
          </div>

          <button
            type="submit"
            className="btn btn-primary btn-block"
            disabled={loginLoading}
          >
            {loginLoading ? '接続中...' : 'ログインしてメールを表示'}
          </button>
        </form>

        {visibleOAuthProviders.length > 0 && onOAuthLogin && (
          <div className={styles.oauthSection}>
            <div className={styles.oauthLead}>
              または外部アカウントでログイン (OAuth 2.0 / OIDC)
            </div>
            <div className={styles.oauthButtons}>
              {visibleOAuthProviders.map((provider) => (
                <button
                  key={provider.id}
                  type="button"
                  className={`btn btn-block ${styles.oauthButton}`}
                  disabled={loginLoading}
                  onClick={() => onOAuthLogin(provider.id)}
                >
                  {provider.displayName} でログイン
                </button>
              ))}
            </div>
          </div>
        )}
      </section>
    </div>
  );
}
