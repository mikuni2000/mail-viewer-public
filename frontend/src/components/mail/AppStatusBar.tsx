import React from 'react';
import {
  FolderInfo,
  QuotaInfo,
  formatFileSize,
  formatLastPolledTime,
} from '../../types/mail';
import styles from './AppStatusBar.module.css';

export interface AppStatusBarProps {
  variant: 'pc' | 'mobile';
  isLoggedIn: boolean;
  authChecked: boolean;
  viewMode?: 'list' | 'detail';
  checkedCount: number;
  emailsStreaming: boolean;
  emailsLoading: boolean;
  emailsCount: number;
  detailLoading: boolean;
  backgroundStatus: string | null;
  emailsError: string;
  lastPolledAt: Date | null;
  currentUsername: string;
  quota: QuotaInfo | null;
  folders: FolderInfo[];
  onOpenNetworkLog: () => void;
}

export function AppStatusBar({
  variant,
  isLoggedIn,
  authChecked,
  viewMode = 'list',
  checkedCount,
  emailsStreaming,
  emailsLoading,
  emailsCount,
  detailLoading,
  backgroundStatus,
  emailsError,
  lastPolledAt,
  currentUsername,
  quota,
  folders,
  onOpenNetworkLog,
}: AppStatusBarProps) {
  const isMobile = variant === 'mobile';
  const showSelection = isMobile ? viewMode === 'list' && checkedCount > 0 : checkedCount > 0;
  const showReady = !emailsError && (isMobile ? (viewMode !== 'list' || checkedCount === 0) && isLoggedIn : checkedCount === 0 && isLoggedIn);
  const totalFolderMessages = folders.reduce((sum, f) => sum + (f.messageCount ?? 0), 0);
  const quotaPercent = quota?.usagePercent ?? 0;
  const quotaLevelClass =
    quotaPercent >= 90 ? styles.quotaCritical : quotaPercent >= 75 ? styles.quotaWarning : '';

  return (
    <footer className="app-statusbar">
      <div
        className={`statusbar-left ${styles.networkLogLink}`}
        onClick={onOpenNetworkLog}
        title="クリックして通信ログを表示"
      >
        {showSelection && (
          <span className="statusbar-selection">{checkedCount}件選択中</span>
        )}
        {emailsStreaming ? (
          <span className="statusbar-loading">
            <span className="spinner-small" />
            <span>
              {isMobile
                ? `${emailsLoading ? 0 : emailsCount}件取得済み...`
                : `読み込み中... (${emailsLoading ? 0 : emailsCount}件取得済み)`}
            </span>
          </span>
        ) : emailsLoading ? (
          <span className="statusbar-loading">
            <span className="spinner-small" />
            <span>読み込み中...</span>
          </span>
        ) : detailLoading ? (
          <span className="statusbar-loading">
            <span className="spinner-small" />
            <span>{isMobile ? '詳細取得中...' : 'メール詳細を取得中...'}</span>
          </span>
        ) : backgroundStatus ? (
          <span className="statusbar-loading">
            <span className="spinner-small" />
            <span>{backgroundStatus}</span>
          </span>
        ) : emailsError ? (
          <span className={styles.error}>⚠️ {emailsError}</span>
        ) : showReady ? (
          <>
            <span className="statusbar-ready">準備完了</span>
            {lastPolledAt && (
              <span className={styles.lastPolled}>
                {isMobile
                  ? lastPolledAt.toLocaleTimeString('ja-JP', {
                      hour: '2-digit',
                      minute: '2-digit',
                      second: '2-digit',
                    })
                  : `最終確認: ${formatLastPolledTime(lastPolledAt)}`}
              </span>
            )}
          </>
        ) : authChecked && !isLoggedIn ? (
          <span className="statusbar-ready">未ログイン</span>
        ) : null}
      </div>
      {isLoggedIn && (
        <div className={`statusbar-right ${styles.accountInfo} ${isMobile ? styles.mobile : ''}`}>
          {currentUsername && <span>{currentUsername}</span>}
          {quota?.supported && (
            <span
              title={`メールボックス使用容量: ${formatFileSize(quota.usageKb * 1024)} / ${formatFileSize(quota.limitKb * 1024)} (${quota.usagePercent}%)`}
              className={`${styles.quota} ${quotaLevelClass}`}
            >
              <span className={styles.quotaTrack}>
                <span
                  className={styles.quotaFill}
                  style={{ width: `${Math.min(100, Math.max(0, quota.usagePercent))}%` }}
                />
              </span>
              {!isMobile && (
                <span>
                  {formatFileSize(quota.usageKb * 1024)} / {formatFileSize(quota.limitKb * 1024)} ({quota.usagePercent}%)
                </span>
              )}
            </span>
          )}
          <span title={`全フォルダーのメール総数: ${totalFolderMessages.toLocaleString()}件`}>
            {folders.some((f) => f.messageCount != null)
              ? `${totalFolderMessages.toLocaleString()}件`
              : '---件'}
          </span>
        </div>
      )}
    </footer>
  );
}
