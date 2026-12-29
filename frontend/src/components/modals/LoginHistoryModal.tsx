import React, { useEffect, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Modal, ModalCloseButton } from '../common/Modal';
import { LoginHistoryGroup } from '../../types/mail';
import { loginHistoryQuery } from '../../api/queries';
import styles from './LoginHistoryModal.module.css';

export interface LoginHistoryModalProps {
  isOpen: boolean;
  onClose: () => void;
  activeAccountId?: string;
}

function formatTimestamp(ms: number): string {
  if (!ms) return '';
  const d = new Date(ms);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}/${pad(d.getMonth() + 1)}/${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
}

function formatAuthType(authType: string, provider?: string | null): string {
  const base =
    authType === 'PASSWORD'
      ? 'パスワード'
      : authType === 'OIDC'
        ? 'OIDC'
        : authType === 'XOAUTH2'
          ? 'XOAUTH2'
          : authType;
  return provider ? `${base} (${provider})` : base;
}

export function LoginHistoryModal({ isOpen, onClose, activeAccountId = '' }: LoginHistoryModalProps) {
  const [selectedTab, setSelectedTab] = useState<'account' | 'app'>('account');
  const {
    data = null,
    isFetching: loading,
    error: queryError,
    refetch,
  } = useQuery({ ...loginHistoryQuery(activeAccountId), enabled: isOpen });
  const error = queryError ? (queryError instanceof Error ? queryError.message : '取得に失敗しました') : '';

  useEffect(() => {
    if (!data) return;
    setSelectedTab(!data.activeAccount && data.appUser ? 'app' : 'account');
  }, [data]);

  const hasBoth = Boolean(data?.activeAccount && data?.appUser);
  const currentGroup: LoginHistoryGroup | null | undefined =
    selectedTab === 'app' && data?.appUser
      ? data.appUser
      : data?.activeAccount || data?.appUser;

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      zIndex={1500}
      maxWidth="680px"
      dialogClassName={styles.dialog}
      ariaLabelledBy="login-history-modal-title"
    >
      <div className={`modal-header ${styles.header}`}>
        <h2 id="login-history-modal-title" className={`modal-title ${styles.title}`}>
          ログイン履歴
        </h2>
        <div className={styles.headerActions}>
          <button
            type="button"
            className={`btn btn-secondary ${styles.smallButton}`}
            onClick={() => void refetch()}
            disabled={loading}
          >
            {loading ? '読込中...' : '更新'}
          </button>
          <ModalCloseButton onClick={onClose} />
        </div>
      </div>

      {hasBoth && (
        <div className={styles.tabs}>
          <button
            type="button"
            onClick={() => setSelectedTab('account')}
            className={`btn btn-secondary ${selectedTab === 'account' ? styles.activeTab : styles.tab}`}
          >
            メールアカウント
          </button>
          <button
            type="button"
            onClick={() => setSelectedTab('app')}
            className={`btn btn-secondary ${selectedTab === 'app' ? styles.activeTab : styles.tab}`}
          >
            アプリログイン
          </button>
        </div>
      )}

      <div className={styles.body}>
        {currentGroup && (
          <div className={styles.groupLabel}>
            {currentGroup.label}
          </div>
        )}

        {error ? (
          <div className={styles.error}>
            {error}
          </div>
        ) : loading && !data ? (
          <div className={styles.status}>
            読み込み中...
          </div>
        ) : !currentGroup || currentGroup.entries.length === 0 ? (
          <div className={styles.status}>
            ログイン履歴はありません
          </div>
        ) : (
          <div className={styles.entries}>
            {currentGroup.entries.map((entry) => (
              <div
                key={entry.id || `${entry.timestamp}-${entry.ipAddress}`}
                className={styles.entry}
              >
                <div className={styles.entryHeader}>
                  <span className={styles.timestamp}>
                    {formatTimestamp(entry.timestamp)}
                  </span>
                  <div className={styles.badges}>
                    <span className={entry.success ? styles.successBadge : styles.failureBadge}>
                      {entry.success ? '成功' : '失敗'}
                    </span>
                    <span className={styles.authTypeBadge}>
                      {formatAuthType(entry.authType, entry.provider)}
                    </span>
                  </div>
                </div>
                <div className={styles.entryDetails}>
                  {entry.ipAddress && <span>IP: {entry.ipAddress}</span>}
                  {entry.clientInfo && <span>{entry.clientInfo}</span>}
                  {!entry.success && entry.reason && (
                    <span className={styles.failureReason}>{entry.reason}</span>
                  )}
                </div>
              </div>
            ))}
          </div>
        )}
      </div>
    </Modal>
  );
}
