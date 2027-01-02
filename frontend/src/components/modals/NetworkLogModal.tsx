import React, { useMemo, useState } from 'react';
import { Modal, ModalCloseButton } from '../common/Modal';
import { clearNetworkLogs, isImapRequest, NetworkLogEntry, useNetworkLogs } from '../../utils/networkActivity';
import styles from './NetworkLogModal.module.css';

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
  const pool = entry.imapPool ? ` [POOL:${entry.imapPool}]` : '';
  return `${time} ${duration.padStart(6, ' ')} ${entry.method} ${shortUrl}${label} ${entry.status}${pool}`;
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
      dialogClassName={styles.dialog}
      ariaLabelledBy="network-log-modal-title"
    >
      <div className={`modal-header ${styles.header}`}>
        <h2 id="network-log-modal-title" className={`modal-title ${styles.title}`}>
          通信ログ
        </h2>
        <div className={styles.headerActions}>
          <button
            type="button"
            className={`btn btn-secondary ${styles.headerButton}`}
            onClick={clearNetworkLogs}
            disabled={logs.length === 0}
          >
            クリア
          </button>
          <button
            type="button"
            className={`btn btn-secondary ${styles.headerButton}`}
            onClick={handleCopy}
            disabled={logs.length === 0}
          >
            {copied ? 'コピー済み' : 'コピー'}
          </button>
          <ModalCloseButton onClick={onClose} />
        </div>
      </div>

      <div className={styles.body}>
        {reversedLogs.length === 0 ? (
          <div className={styles.empty}>
            通信ログはまだありません
          </div>
        ) : (
          <div className={styles.entries}>
            {reversedLogs.map((entry) => {
              const isImap = isImapRequest(entry);
              const stateClass =
                entry.state === 'pending'
                  ? styles.pending
                  : entry.state === 'error'
                    ? styles.failed
                    : '';
              const { text: durationText, isSlow } = formatDuration(entry.durationMs, '...');
              return (
                <div
                  key={entry.id}
                  className={`${styles.entry} ${isImap ? styles.imapEntry : styles.otherEntry} ${stateClass}`}
                  data-kind={isImap ? 'imap' : 'other'}
                >
                  <div className={styles.topRow}>
                    <span className={styles.muted}>
                      {formatTimeWithoutMs(entry.startedAt)}
                    </span>
                    <span className={isSlow ? styles.slowDuration : styles.duration}>
                      {durationText}
                    </span>
                    <span className={styles.status}>
                      {entry.status}
                    </span>
                    {entry.imapPool && (
                      <span
                        className={`${styles.poolBadge} ${
                          entry.imapPool === 'HIT'
                            ? styles.poolHit
                            : entry.imapPool === 'MISS'
                              ? styles.poolMiss
                              : styles.poolMixed
                        }`}
                        title="IMAPコネクションプール"
                      >
                        POOL {entry.imapPool}
                      </span>
                    )}
                  </div>
                  <div className={styles.bottomRow}>
                    <span className={styles.request}>
                      <strong className={styles.method}>{entry.method}</strong> {formatShortUrl(entry.url)}
                    </span>
                    {entry.label && (
                      <span className={styles.label}>
                        ({entry.label})
                      </span>
                    )}
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>
    </Modal>
  );
}
