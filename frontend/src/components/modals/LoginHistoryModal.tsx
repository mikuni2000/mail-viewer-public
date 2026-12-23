'use client';

import React, { useCallback, useEffect, useState } from 'react';
import { Modal, ModalCloseButton } from '../common/Modal';
import { LoginHistoryGroup, LoginHistoryResponse } from '../../types/mail';
import { createAuthFetch } from '../../utils/mailApi';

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
  const [data, setData] = useState<LoginHistoryResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [selectedTab, setSelectedTab] = useState<'account' | 'app'>('account');

  const fetchHistory = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const authFetch = createAuthFetch(() => activeAccountId);
      const res = await authFetch('/api/login-history');
      const json = await res.json();
      if (!res.ok) {
        throw new Error(json?.error || `HTTP ${res.status}`);
      }
      const typed = json as LoginHistoryResponse;
      setData(typed);
      if (!typed.activeAccount && typed.appUser) {
        setSelectedTab('app');
      } else if (typed.activeAccount) {
        setSelectedTab('account');
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : '取得に失敗しました');
    } finally {
      setLoading(false);
    }
  }, [activeAccountId]);

  useEffect(() => {
    if (isOpen) {
      fetchHistory();
    }
  }, [isOpen, fetchHistory]);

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
      dialogStyle={{
        maxHeight: '86dvh',
        padding: 0,
        display: 'flex',
        flexDirection: 'column',
        overflow: 'hidden',
      }}
      ariaLabelledBy="login-history-modal-title"
    >
      <div
        className="modal-header"
        style={{
          padding: '12px 16px',
          marginBottom: 0,
          flexShrink: 0,
          alignItems: 'center',
          gap: '8px',
        }}
      >
        <h2 id="login-history-modal-title" className="modal-title" style={{ whiteSpace: 'nowrap' }}>
          ログイン履歴
        </h2>
        <div style={{ display: 'flex', alignItems: 'center', gap: '6px', flexShrink: 0 }}>
          <button
            type="button"
            className="btn btn-secondary"
            onClick={fetchHistory}
            disabled={loading}
            style={{ fontSize: '0.78rem', padding: '4px 10px' }}
          >
            {loading ? '読込中...' : '更新'}
          </button>
          <ModalCloseButton onClick={onClose} />
        </div>
      </div>

      {hasBoth && (
        <div
          style={{
            display: 'flex',
            gap: '6px',
            padding: '8px 16px',
            borderBottom: '1px solid var(--border-color)',
            backgroundColor: 'var(--bg-subtle)',
            flexShrink: 0,
          }}
        >
          <button
            type="button"
            className="btn btn-secondary"
            onClick={() => setSelectedTab('account')}
            style={{
              fontSize: '0.78rem',
              padding: '4px 10px',
              fontWeight: selectedTab === 'account' ? 700 : 400,
              backgroundColor: selectedTab === 'account' ? 'var(--bg-active)' : undefined,
              borderColor: selectedTab === 'account' ? 'var(--accent-color)' : undefined,
              color: selectedTab === 'account' ? 'var(--accent-text)' : undefined,
            }}
          >
            メールアカウント
          </button>
          <button
            type="button"
            className="btn btn-secondary"
            onClick={() => setSelectedTab('app')}
            style={{
              fontSize: '0.78rem',
              padding: '4px 10px',
              fontWeight: selectedTab === 'app' ? 700 : 400,
              backgroundColor: selectedTab === 'app' ? 'var(--bg-active)' : undefined,
              borderColor: selectedTab === 'app' ? 'var(--accent-color)' : undefined,
              color: selectedTab === 'app' ? 'var(--accent-text)' : undefined,
            }}
          >
            アプリログイン
          </button>
        </div>
      )}

      <div
        style={{
          padding: '12px 16px',
          flex: 1,
          overflowY: 'auto',
          overflowX: 'hidden',
        }}
      >
        {currentGroup && (
          <div
            style={{
              fontSize: '0.8rem',
              color: 'var(--text-muted)',
              marginBottom: '10px',
              wordBreak: 'break-all',
            }}
          >
            {currentGroup.label}
          </div>
        )}

        {error ? (
          <div
            style={{
              padding: '12px',
              borderRadius: '6px',
              border: '1px solid var(--auth-chip-fail-border)',
              backgroundColor: 'var(--auth-chip-fail-bg)',
              color: 'var(--auth-chip-fail-text)',
              fontSize: '0.84rem',
            }}
          >
            {error}
          </div>
        ) : loading && !data ? (
          <div style={{ padding: '24px 0', textAlign: 'center', color: 'var(--text-muted)', fontSize: '0.85rem' }}>
            読み込み中...
          </div>
        ) : !currentGroup || currentGroup.entries.length === 0 ? (
          <div style={{ padding: '24px 0', textAlign: 'center', color: 'var(--text-muted)', fontSize: '0.85rem' }}>
            ログイン履歴はありません
          </div>
        ) : (
          <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
            {currentGroup.entries.map((entry) => (
              <div
                key={entry.id || `${entry.timestamp}-${entry.ipAddress}`}
                style={{
                  border: '1px solid var(--border-color)',
                  borderRadius: '6px',
                  padding: '8px 10px',
                  backgroundColor: 'var(--bg-card)',
                  display: 'flex',
                  flexDirection: 'column',
                  gap: '4px',
                }}
              >
                <div
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    flexWrap: 'wrap',
                    gap: '6px',
                  }}
                >
                  <span
                    style={{
                      fontFamily: 'ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace',
                      fontSize: '0.8rem',
                      color: 'var(--text-primary)',
                    }}
                  >
                    {formatTimestamp(entry.timestamp)}
                  </span>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '6px', flexWrap: 'wrap' }}>
                    <span
                      style={{
                        fontSize: '0.72rem',
                        fontWeight: 600,
                        padding: '1px 7px',
                        borderRadius: '9999px',
                        backgroundColor: entry.success ? 'var(--auth-chip-pass-bg)' : 'var(--auth-chip-fail-bg)',
                        color: entry.success ? 'var(--auth-chip-pass-text)' : 'var(--auth-chip-fail-text)',
                        border: `1px solid ${entry.success ? 'var(--auth-chip-pass-border)' : 'var(--auth-chip-fail-border)'}`,
                      }}
                    >
                      {entry.success ? '成功' : '失敗'}
                    </span>
                    <span
                      style={{
                        fontSize: '0.72rem',
                        padding: '1px 7px',
                        borderRadius: '9999px',
                        backgroundColor: 'var(--badge-bg)',
                        color: 'var(--badge-text)',
                      }}
                    >
                      {formatAuthType(entry.authType, entry.provider)}
                    </span>
                  </div>
                </div>
                <div
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    flexWrap: 'wrap',
                    gap: '8px',
                    fontSize: '0.76rem',
                    color: 'var(--text-muted)',
                  }}
                >
                  {entry.ipAddress && <span>IP: {entry.ipAddress}</span>}
                  {entry.clientInfo && <span>{entry.clientInfo}</span>}
                  {!entry.success && entry.reason && (
                    <span style={{ color: 'var(--auth-chip-fail-text)' }}>{entry.reason}</span>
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
