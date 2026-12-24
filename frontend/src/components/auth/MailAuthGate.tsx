import React from 'react';
import { LoginScreen } from './LoginScreen';
import type { MailViewerState } from '../../hooks/useMailViewer';

export interface MailAuthGateProps {
  viewer: MailViewerState;
  children: React.ReactNode;
}

/**
 * 認証確認中ローディング・ログイン画面・認証済みビューア本体の切り替えを共通化するゲート。
 */
export function MailAuthGate({ viewer, children }: MailAuthGateProps) {
  if (!viewer.authChecked) {
    return (
      <div className="login-container">
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: '10px',
            color: 'var(--text-muted)',
            fontSize: '14px',
          }}
        >
          <span className="spinner-small" />
          <span>読み込み中...</span>
        </div>
      </div>
    );
  }

  if (!viewer.isLoggedIn) {
    return (
      <LoginScreen
        usernameInput={viewer.usernameInput}
        setUsernameInput={viewer.setUsernameInput}
        passwordInput={viewer.passwordInput}
        setPasswordInput={viewer.setPasswordInput}
        loginLoading={viewer.loginLoading}
        loginError={viewer.loginError}
        handleLogin={viewer.handleLogin}
        oauthProviders={viewer.oauthProviders}
        onOAuthLogin={viewer.handleOAuthLogin}
        appLoggedIn={viewer.appLoggedIn}
        appUser={viewer.appUser}
        onLogout={viewer.handleLogout}
      />
    );
  }

  return <>{children}</>;
}
