'use client';

import React, { useEffect, useState } from 'react';
import { Modal, ModalCloseButton } from '../common/Modal';
import { trackedFetch } from '../../utils/networkActivity';

export interface AboutModalProps {
  isOpen: boolean;
  onClose: () => void;
}

interface DebugSection {
  id?: string;
  title: string;
  entries: Record<string, unknown>;
}

interface ServerDebugInfo {
  sections?: DebugSection[];
  env?: Record<string, string>;
}

export function AboutModal({ isOpen, onClose }: AboutModalProps) {
  const [copied, setCopied] = useState(false);
  const [serverInfo, setServerInfo] = useState<ServerDebugInfo | null>(null);
  const [serverError, setServerError] = useState<string>('');
  const [loadingServer, setLoadingServer] = useState(false);

  useEffect(() => {
    if (!isOpen) return;
    setCopied(false);
    setServerError('');
    setLoadingServer(true);

    let active = true;
    trackedFetch('/api/debug/info')
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`);
        return res.json();
      })
      .then((data: ServerDebugInfo) => {
        if (active) {
          setServerInfo(data);
        }
      })
      .catch((err) => {
        if (active) {
          setServerError(err instanceof Error ? err.message : String(err));
        }
      })
      .finally(() => {
        if (active) {
          setLoadingServer(false);
        }
      });

    return () => {
      active = false;
    };
  }, [isOpen]);

  const fullExport = serverInfo?.sections
    ? { sections: serverInfo.sections }
    : { env: serverInfo?.env || null };

  const handleCopy = async () => {
    try {
      await navigator.clipboard?.writeText(JSON.stringify(fullExport, null, 2));
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch (e) {
      console.error('Failed to copy debug info:', e);
    }
  };

  const formatValue = (val: unknown): string => {
    if (val === undefined) return 'undefined';
    if (val === null) return 'null';
    if (typeof val === 'object') {
      try {
        return JSON.stringify(val);
      } catch {
        return String(val);
      }
    }
    return String(val);
  };

  const renderSection = (title: string, record: Record<string, unknown>) => {
    const entries = Object.entries(record);
    return (
      <div style={{ marginBottom: '14px' }}>
        <div
          style={{
            fontSize: '0.78rem',
            fontWeight: 700,
            color: 'var(--text-secondary)',
            marginBottom: '6px',
          }}
        >
          {title}
        </div>
        <div
          style={{
            border: '1px solid var(--border-color)',
            borderRadius: '8px',
            overflow: 'hidden',
            backgroundColor: 'var(--bg-subtle)',
          }}
        >
          {entries.map(([key, value], idx) => (
            <div
              key={key}
              style={{
                display: 'flex',
                gap: '10px',
                padding: '5px 10px',
                borderBottom: idx < entries.length - 1 ? '1px solid var(--border-subtle)' : 'none',
                fontSize: '11px',
                lineHeight: 1.4,
                alignItems: 'flex-start',
              }}
            >
              <span
                style={{
                  flex: '0 0 min(180px, 40%)',
                  fontWeight: 700,
                  color: 'var(--text-secondary)',
                  fontFamily: 'monospace',
                  wordBreak: 'break-word',
                }}
              >
                {key}
              </span>
              <span
                style={{
                  flex: 1,
                  minWidth: 0,
                  color:
                    typeof value === 'string' && (value.startsWith('(未設定') || value.startsWith('(機密'))
                      ? 'var(--text-muted)'
                      : 'var(--text-primary)',
                  fontFamily: 'monospace',
                  wordBreak: 'break-all',
                  whiteSpace: 'pre-wrap',
                }}
              >
                {formatValue(value)}
              </span>
            </div>
          ))}
        </div>
      </div>
    );
  };

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      zIndex={1500}
      maxWidth="640px"
      dialogStyle={{
        maxHeight: '88dvh',
        padding: 0,
        display: 'flex',
        flexDirection: 'column',
        overflow: 'hidden',
      }}
      ariaLabelledBy="about-modal-title"
    >
        {/* ヘッダー */}
        <div
          className="modal-header"
          style={{
            padding: '14px 20px',
            marginBottom: 0,
            flexShrink: 0,
          }}
        >
          <h2 id="about-modal-title" className="modal-title">
            IMAPメールについて
          </h2>
          <ModalCloseButton onClick={onClose} />
        </div>

        {/* パラメータ一覧 */}
        <div
          style={{
            padding: '16px 20px',
            overflowY: 'auto',
            overflowX: 'hidden',
            flex: 1,
            userSelect: 'text',
            WebkitUserSelect: 'text',
          }}
        >
          {loadingServer && (
            <div style={{ fontSize: '0.8rem', color: 'var(--text-muted)', marginBottom: '12px' }}>
              ⏳ サーバー設定・環境変数を読み込み中...
            </div>
          )}
          {serverError && (
            <div style={{ fontSize: '0.8rem', color: '#ef4444', marginBottom: '12px' }}>
              サーバー設定の取得に失敗しました: {serverError}
            </div>
          )}
          {renderSection('フロントエンド ビルド情報', {
            バージョン: process.env.NEXT_PUBLIC_APP_VERSION || '不明',
            ビルド日時: process.env.NEXT_PUBLIC_BUILD_TIME || '不明',
          })}
          {serverInfo?.sections
            ? serverInfo.sections.map((section) => (
                <React.Fragment key={section.id || section.title}>
                  {renderSection(section.title, section.entries)}
                </React.Fragment>
              ))
            : serverInfo?.env && renderSection('環境変数（非機密）', serverInfo.env)}
        </div>

        {/* フッター */}
        <div
          style={{
            display: 'flex',
            justifyContent: 'flex-end',
            gap: '10px',
            padding: '12px 20px',
            borderTop: '1px solid var(--border-color)',
            flexShrink: 0,
          }}
        >
          <button
            type="button"
            className="btn btn-secondary"
            onClick={handleCopy}
          >
            {copied ? 'コピーしました' : 'JSONコピー'}
          </button>
          <button
            type="button"
            className="btn btn-primary"
            onClick={onClose}
          >
            閉じる
          </button>
        </div>
    </Modal>
  );
}
