'use client';

import React from 'react';
import { AppUserInfo, OAuthProviderInfo } from '../../types/mail';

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
          <div
            style={{
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
              gap: '8px',
              padding: '10px 12px',
              marginBottom: '16px',
              borderRadius: '6px',
              border: '1px solid var(--border-color)',
              backgroundColor: 'var(--bg-body)',
              fontSize: '0.85rem',
            }}
          >
            <span>
              <strong>{appUser.displayName}</strong> でログイン中
            </span>
            {onLogout && (
              <button
                type="button"
                onClick={onLogout}
                style={{
                  padding: '4px 10px',
                  borderRadius: '4px',
                  border: '1px solid var(--border-color)',
                  backgroundColor: 'transparent',
                  color: 'var(--text-primary)',
                  cursor: 'pointer',
                  fontSize: '0.78rem',
                }}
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
          <div style={{ marginTop: '20px', paddingTop: '16px', borderTop: '1px solid var(--border-color)' }}>
            <div style={{ fontSize: '0.8rem', color: 'var(--text-muted)', textAlign: 'center', marginBottom: '10px' }}>
              または外部アカウントでログイン (OAuth 2.0 / OIDC)
            </div>
            <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
              {visibleOAuthProviders.map((provider) => (
                <button
                  key={provider.id}
                  type="button"
                  className="btn btn-block"
                  disabled={loginLoading}
                  onClick={() => onOAuthLogin(provider.id)}
                  style={{
                    border: '1px solid var(--border-color)',
                    backgroundColor: 'var(--bg-card)',
                    color: 'var(--text-primary)',
                    fontWeight: 500,
                  }}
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
