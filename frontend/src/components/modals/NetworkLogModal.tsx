'use client';

import React, { useMemo, useState } from 'react';
import { Modal, ModalCloseButton } from '../common/Modal';
import { clearNetworkLogs, NetworkLogEntry, useNetworkLogs } from '../../utils/networkActivity';

export interface NetworkLogModalProps {
  isOpen: boolean;
  onClose: () => void;
}

function formatTimeWithoutMs(startedAt: string): string {
  return startedAt.replace(/\.\d+$/, '');
}

function formatShortUrl(url: string): string {
  return url.replace(/^\/api\//, '');
}

function formatDuration(durationMs: number | null, fallback: string): { text: string; isSlow: boolean } {
  if (durationMs === null) {
    return { text: fallback, isSlow: false };
  }
  if (durationMs >= 10_000) {
    return { text: `${Math.round(durationMs / 1000)}s`, isSlow: true };
  }
  return { text: `${durationMs}ms`, isSlow: false };
}

function formatLogLine(entry: NetworkLogEntry): string {
  const time = formatTimeWithoutMs(entry.startedAt);
  const { text: duration } = formatDuration(entry.durationMs, '-');
  const shortUrl = formatShortUrl(entry.url);
  const label = entry.label ? ` (${entry.label})` : '';
  return `${time} ${duration.padStart(6, ' ')} ${entry.method} ${shortUrl}${label} ${entry.status}`;
}

export function NetworkLogModal({ isOpen, onClose }: NetworkLogModalProps) {
  const logs = useNetworkLogs();
  const [copied, setCopied] = useState(false);

  const reversedLogs = useMemo(() => [...logs].reverse(), [logs]);

  const handleCopy = async () => {
    if (reversedLogs.length === 0) return;
    try {
      const text = reversedLogs.map(formatLogLine).join('\n');
      await navigator.clipboard.writeText(text);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      // クリップボード失敗時は無視
    }
  };

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      zIndex={1500}
      maxWidth="820px"
      dialogStyle={{
        maxHeight: '86dvh',
        padding: 0,
        display: 'flex',
        flexDirection: 'column',
        overflow: 'hidden',
      }}
      ariaLabelledBy="network-log-modal-title"
    >
      <div
        className="modal-header"
        style={{
          padding: '12px 16px',
          marginBottom: 0,
          flexShrink: 0,
          alignItems: 'flex-start',
          gap: '8px',
        }}
      >
        <h2 id="network-log-modal-title" className="modal-title" style={{ whiteSpace: 'nowrap', paddingTop: '2px' }}>
          通信ログ
        </h2>
        <div style={{ display: 'flex', alignItems: 'center', gap: '6px', flexShrink: 0 }}>
          <button
            type="button"
            className="btn btn-secondary"
            onClick={clearNetworkLogs}
            disabled={logs.length === 0}
            style={{ fontSize: '0.78rem', padding: '4px 10px' }}
          >
            クリア
          </button>
          <button
            type="button"
            className="btn btn-secondary"
            onClick={handleCopy}
            disabled={logs.length === 0}
            style={{ fontSize: '0.78rem', padding: '4px 10px' }}
          >
            {copied ? 'コピー済み' : 'コピー'}
          </button>
          <ModalCloseButton onClick={onClose} />
        </div>
      </div>

      <div
        style={{
          padding: '10px 12px',
          flex: 1,
          overflowY: 'auto',
          overflowX: 'auto',
        }}
      >
        {reversedLogs.length === 0 ? (
          <div
            style={{
              padding: '24px 0',
              textAlign: 'center',
              color: 'var(--text-muted)',
              fontSize: '13px',
            }}
          >
            通信ログはまだありません
          </div>
        ) : (
          <div
            style={{
              fontFamily: 'ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace',
              fontSize: '12px',
              lineHeight: 1.55,
              display: 'flex',
              flexDirection: 'column',
              gap: '2px',
            }}
          >
            {reversedLogs.map((entry) => {
              const statusColor =
                entry.state === 'pending'
                  ? '#3b82f6'
                  : entry.state === 'error'
                    ? '#ef4444'
                    : '#16a34a';
              const { text: durationText, isSlow } = formatDuration(entry.durationMs, '...');
              return (
                <div
                  key={entry.id}
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    gap: '6px',
                    whiteSpace: 'nowrap',
                    padding: '2px 4px',
                    borderRadius: '4px',
                    backgroundColor:
                      entry.state === 'error'
                        ? 'rgba(239, 68, 68, 0.08)'
                        : entry.state === 'pending'
                          ? 'rgba(59, 130, 246, 0.08)'
                          : 'transparent',
                  }}
                >
                  <span style={{ color: 'var(--text-muted)', flexShrink: 0 }}>
                    {formatTimeWithoutMs(entry.startedAt)}
                  </span>
                  <span
                    style={{
                      width: '48px',
                      textAlign: 'right',
                      flexShrink: 0,
                      color: isSlow ? '#ef4444' : 'var(--text-muted)',
                      fontWeight: isSlow ? 600 : undefined,
                    }}
                  >
                    {durationText}
                  </span>
                  <span
                    style={{
                      color: 'var(--text-primary)',
                      flexShrink: 0,
                    }}
                  >
                    <strong style={{ fontWeight: 600 }}>{entry.method}</strong> {formatShortUrl(entry.url)}
                  </span>
                  {entry.label && (
                    <span style={{ color: 'var(--text-muted)', flexShrink: 0 }}>
                      ({entry.label})
                    </span>
                  )}
                  <span
                    style={{
                      fontWeight: 600,
                      flexShrink: 0,
                      color: statusColor,
                    }}
                  >
                    {entry.status}
                  </span>
                </div>
              );
            })}
          </div>
        )}
      </div>
    </Modal>
  );
}
