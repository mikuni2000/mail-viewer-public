'use client';

import React, { useEffect, useRef } from 'react';
import { Modal, ModalCloseButton } from '../common/Modal';
import { OAuthProviderInfo } from '../../types/mail';

export interface AddAccountModalProps {
  isOpen: boolean;
  onClose: () => void;
  username: string;
  setUsername: (u: string) => void;
  password: string;
  setPassword: (p: string) => void;
  loading: boolean;
  error: string;
  onSubmit: (e: React.FormEvent) => void;
  oauthProviders?: OAuthProviderInfo[];
  onOAuthLogin?: (providerId: string) => void;
}

export function AddAccountModal({
  isOpen,
  onClose,
  username,
  setUsername,
  password,
  setPassword,
  loading,
  error,
  onSubmit,
  oauthProviders = [],
  onOAuthLogin,
}: AddAccountModalProps) {
  const usernameInputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (isOpen) {
      setTimeout(() => {
        if (usernameInputRef.current) {
          usernameInputRef.current.focus();
        }
      }, 50);
    }
  }, [isOpen]);

  const mailOAuthProviders = oauthProviders.filter((p) => p.role !== 'APP_LOGIN');

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      dialogStyle={{ padding: '24px' }}
      ariaLabelledBy="add-account-modal-title"
    >
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '16px' }}>
          <h3
            id="add-account-modal-title"
            style={{ margin: 0, fontSize: '1.2rem', fontWeight: 600, color: 'var(--text-primary)' }}
          >
            アカウント追加
          </h3>
          <ModalCloseButton
            onClick={onClose}
            style={{ fontSize: '1.4rem', padding: '4px 8px' }}
          >
            ×
          </ModalCloseButton>
        </div>

        <p style={{ margin: '0 0 16px 0', fontSize: '0.875rem', color: 'var(--text-muted)' }}>
          追加のアカウント情報を入力して接続すると、上部のタブで切り替えて利用できるようになります。
        </p>

        {error && (
          <div
            style={{
              padding: '10px 14px',
              backgroundColor: 'rgba(239, 68, 68, 0.12)',
              border: '1px solid #ef4444',
              borderRadius: '6px',
              color: '#ef4444',
              fontSize: '0.875rem',
              marginBottom: '16px',
            }}
          >
            {error}
          </div>
        )}

        <form onSubmit={onSubmit}>

          <div style={{ marginBottom: '14px' }}>
            <label
              htmlFor="modal-username-input"
              style={{
                display: 'block',
                fontSize: '0.875rem',
                fontWeight: 500,
                marginBottom: '6px',
                color: 'var(--text-primary)',
              }}
            >
              ユーザー名
            </label>
            <input
              ref={usernameInputRef}
              type="text"
              id="modal-username-input"
              required
              autoComplete="username"
              placeholder="user@example.com"
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              style={{
                width: '100%',
                padding: '9px 12px',
                borderRadius: '6px',
                border: '1px solid var(--border-color)',
                backgroundColor: 'var(--bg-input, var(--bg-card))',
                color: 'var(--text-primary)',
                fontSize: '0.9rem',
                outline: 'none',
                boxSizing: 'border-box',
              }}
            />
          </div>

          <div style={{ marginBottom: '20px' }}>
            <label
              htmlFor="modal-password-input"
              style={{
                display: 'block',
                fontSize: '0.875rem',
                fontWeight: 500,
                marginBottom: '6px',
                color: 'var(--text-primary)',
              }}
            >
              パスワード
            </label>
            <input
              type="password"
              id="modal-password-input"
              required
              autoComplete="current-password"
              placeholder="••••••••"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              style={{
                width: '100%',
                padding: '9px 12px',
                borderRadius: '6px',
                border: '1px solid var(--border-color)',
                backgroundColor: 'var(--bg-input, var(--bg-card))',
                color: 'var(--text-primary)',
                fontSize: '0.9rem',
                outline: 'none',
                boxSizing: 'border-box',
              }}
            />
          </div>

          <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '10px' }}>
            <button
              type="button"
              onClick={onClose}
              disabled={loading}
              style={{
                padding: '8px 16px',
                borderRadius: '6px',
                border: '1px solid var(--border-color)',
                backgroundColor: 'transparent',
                color: 'var(--text-primary)',
                cursor: 'pointer',
                fontSize: '0.875rem',
              }}
            >
              キャンセル
            </button>
            <button
              type="submit"
              disabled={loading}
              style={{
                padding: '8px 18px',
                borderRadius: '6px',
                border: 'none',
                backgroundColor: 'var(--color-primary, #2563eb)',
                color: '#ffffff',
                fontWeight: 600,
                cursor: loading ? 'not-allowed' : 'pointer',
                fontSize: '0.875rem',
                opacity: loading ? 0.7 : 1,
              }}
            >
              {loading ? '接続中...' : '接続して追加'}
            </button>
          </div>
        </form>

        {mailOAuthProviders.length > 0 && onOAuthLogin && (
          <div style={{ marginTop: '18px', paddingTop: '14px', borderTop: '1px solid var(--border-color)' }}>
            <div style={{ fontSize: '0.8rem', color: 'var(--text-muted)', textAlign: 'center', marginBottom: '10px' }}>
              または外部アカウントを追加 (OAuth 2.0)
            </div>
            <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
              {mailOAuthProviders.map((provider) => (
                <button
                  key={provider.id}
                  type="button"
                  disabled={loading}
                  onClick={() => onOAuthLogin(provider.id)}
                  style={{
                    width: '100%',
                    padding: '9px 14px',
                    borderRadius: '6px',
                    border: '1px solid var(--border-color)',
                    backgroundColor: 'var(--bg-card)',
                    color: 'var(--text-primary)',
                    cursor: loading ? 'not-allowed' : 'pointer',
                    fontSize: '0.875rem',
                    fontWeight: 500,
                  }}
                >
                  {provider.displayName} を追加
                </button>
              ))}
            </div>
          </div>
        )}
    </Modal>
  );
}
