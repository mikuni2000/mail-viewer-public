'use client';

import React from 'react';
import {
  FolderInfo,
  QuotaInfo,
  formatFileSize,
  formatLastPolledTime,
} from '../../types/mail';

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

  return (
    <footer className="app-statusbar">
      <div
        className="statusbar-left"
        onClick={onOpenNetworkLog}
        style={{ cursor: 'pointer' }}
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
          <span style={{ color: '#ef4444' }}>⚠️ {emailsError}</span>
        ) : showReady ? (
          <>
            <span className="statusbar-ready">準備完了</span>
            {lastPolledAt && (
              <span
                style={{
                  color: 'var(--text-muted)',
                  fontSize: '11px',
                  fontVariantNumeric: 'tabular-nums',
                }}
              >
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
        <div
          className="statusbar-right"
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: isMobile ? '10px' : '12px',
            color: 'var(--text-muted)',
            fontSize: '11px',
            userSelect: 'none',
            fontVariantNumeric: 'tabular-nums',
            ...(isMobile ? { whiteSpace: 'nowrap' as const } : {}),
          }}
        >
          {currentUsername && <span>{currentUsername}</span>}
          {quota?.supported && (
            <span
              title={`メールボックス使用容量: ${formatFileSize(quota.usageKb * 1024)} / ${formatFileSize(quota.limitKb * 1024)} (${quota.usagePercent}%)`}
              style={{
                display: 'inline-flex',
                alignItems: 'center',
                gap: '6px',
                color:
                  quota.usagePercent >= 90
                    ? '#ef4444'
                    : quota.usagePercent >= 75
                      ? '#f59e0b'
                      : 'var(--text-muted)',
              }}
            >
              <span
                style={{
                  width: isMobile ? '40px' : '48px',
                  height: '5px',
                  backgroundColor: 'var(--border-color, rgba(128, 128, 128, 0.25))',
                  borderRadius: '999px',
                  overflow: 'hidden',
                  display: 'inline-block',
                }}
              >
                <span
                  style={{
                    display: 'block',
                    width: `${Math.min(100, Math.max(0, quota.usagePercent))}%`,
                    height: '100%',
                    backgroundColor:
                      quota.usagePercent >= 90
                        ? '#ef4444'
                        : quota.usagePercent >= 75
                          ? '#f59e0b'
                          : 'var(--accent-color, #3b82f6)',
                    borderRadius: '999px',
                  }}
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
