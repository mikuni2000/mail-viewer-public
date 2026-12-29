import React, { useEffect, useRef } from 'react';
import { Modal, ModalCloseButton } from '../common/Modal';
import styles from './AddAccountModal.module.css';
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
      dialogClassName={styles.dialog}
      ariaLabelledBy="add-account-modal-title"
    >
        <div className={styles.header}>
          <h3 id="add-account-modal-title" className={styles.title}>
            アカウント追加
          </h3>
          <ModalCloseButton
            onClick={onClose}
            className={styles.closeButton}
          >
            ×
          </ModalCloseButton>
        </div>

        <p className={styles.description}>
          追加のアカウント情報を入力して接続すると、上部のタブで切り替えて利用できるようになります。
        </p>

        {error && (
          <div className={styles.error}>
            {error}
          </div>
        )}

        <form onSubmit={onSubmit}>
          <div className={styles.usernameField}>
            <label htmlFor="modal-username-input" className={styles.label}>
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
              className={styles.input}
            />
          </div>

          <div className={styles.passwordField}>
            <label htmlFor="modal-password-input" className={styles.label}>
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
              className={styles.input}
            />
          </div>

          <div className="modal-footer">
            <button
              type="button"
              onClick={onClose}
              disabled={loading}
              className={styles.cancelButton}
            >
              キャンセル
            </button>
            <button
              type="submit"
              disabled={loading}
              className={styles.submitButton}
            >
              {loading ? '接続中...' : '接続して追加'}
            </button>
          </div>
        </form>

        {mailOAuthProviders.length > 0 && onOAuthLogin && (
          <div className={styles.oauthSection}>
            <div className={styles.oauthLabel}>
              または外部アカウントを追加 (OAuth 2.0)
            </div>
            <div className={styles.oauthList}>
              {mailOAuthProviders.map((provider) => (
                <button
                  key={provider.id}
                  type="button"
                  disabled={loading}
                  onClick={() => onOAuthLogin(provider.id)}
                  className={styles.oauthButton}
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
