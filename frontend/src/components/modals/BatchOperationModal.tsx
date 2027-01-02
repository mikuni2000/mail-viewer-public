import React, { useState } from 'react';
import { FolderInfo, FolderRole, formatFolderDisplayName } from '../../types/mail';
import { FolderIcon } from '../common/FolderIcon';
import { Modal, ModalCloseButton } from '../common/Modal';
import styles from './BatchOperationModal.module.css';

export interface ConfirmOption {
  key: string;
  label: string;
}

export interface BatchOperationModalProps {
  isOpen: boolean;
  phase: 'confirm' | 'processing' | 'completed';
  title: string;
  // 確認情報 (phase === 'confirm')
  confirmMessage?: React.ReactNode;
  confirmLabel?: string;
  cancelLabel?: string;
  isDanger?: boolean;
  confirmOptions?: ConfirmOption[];
  /** 渡したときだけ「振り分け設定を開く」を出す */
  onOpenSortRules?: () => void;
  onConfirm?: (checkedKeys: ReadonlySet<string>) => void;
  onCancel?: () => void;
  // 進捗情報 (phase === 'processing')
  current?: number;
  total?: number;
  currentChunk?: number;
  totalChunks?: number;
  isAborting?: boolean;
  onAbort?: () => void;
  // 結果情報 (phase === 'completed')
  totalProcessed?: number;
  movedCount?: number;
  skippedCount?: number;
  skipReasons?: Record<string, number>;
  failedCount?: number;
  destinations?: Record<string, number>;
  folders?: FolderInfo[];
  onClose?: () => void;
}

const SKIP_REASON_ENTRIES: { key: string; label: string }[] = [
  { key: 'FLAGGED', label: 'フラグ付き' },
  { key: 'SAME_FOLDER', label: '同じフォルダーにある' },
  { key: 'NOT_FOUND', label: '移動・削除済み' },
];

export function BatchOperationModal({
  isOpen,
  phase,
  title,
  confirmMessage,
  confirmLabel = '実行する',
  cancelLabel = 'キャンセル',
  isDanger = false,
  confirmOptions = [],
  onOpenSortRules,
  onConfirm,
  onCancel,
  current = 0,
  total = 0,
  isAborting = false,
  onAbort,
  totalProcessed = 0,
  movedCount = 0,
  skippedCount = 0,
  skipReasons,
  failedCount = 0,
  destinations,
  folders,
  onClose,
}: BatchOperationModalProps) {
  const [checkedKeys, setCheckedKeys] = useState<ReadonlySet<string>>(() => new Set());
  const percent = total > 0 ? Math.min(100, Math.round((current / total) * 100)) : 0;
  const folderOrderMap = new Map<string, number>();
  const folderRoleMap = new Map<string, FolderRole>();
  (folders ?? []).forEach((f, idx) => {
    folderOrderMap.set(f.fullName, idx);
    if (f.role) {
      folderRoleMap.set(f.fullName, f.role);
    }
  });
  const destinationEntries = destinations
    ? Object.entries(destinations).sort(([a], [b]) => {
        const orderA = folderOrderMap.get(a);
        const orderB = folderOrderMap.get(b);
        if (orderA !== undefined && orderB !== undefined) return orderA - orderB;
        if (orderA !== undefined) return -1;
        if (orderB !== undefined) return 1;
        return a.localeCompare(b, 'ja');
      })
    : [];
  const skipReasonEntries = skipReasons
    ? SKIP_REASON_ENTRIES
        .map(({ key, label }) => ({ key, label, count: skipReasons[key] ?? 0 }))
        .filter((entry) => entry.count > 0)
    : [];

  return (
    <Modal
      isOpen={isOpen}
      onClose={() => {
        if (phase === 'confirm' && onCancel) onCancel();
        else if (phase === 'completed' && onClose) onClose();
      }}
      closeOnEscape={phase !== 'processing'}
      zIndex={1600}
      backdropClassName={styles.backdrop}
      maxWidth="460px"
      dialogClassName={
        phase === 'processing' ? `${styles.dialog} ${styles.centered}` : styles.dialog
      }
      ariaLabelledBy="batch-modal-title"
    >
        {phase === 'confirm' ? (
          /* ===== 1. 事前確認画面 (Confirm Phase) ===== */
          <div key="confirm" className={styles.phase}>
            <div className="modal-header">
              <h2 id="batch-modal-title" className={isDanger ? `modal-title ${styles.dangerTitle}` : 'modal-title'}>
                {title}
              </h2>
              <ModalCloseButton onClick={() => onCancel?.()} />
            </div>

            <div className={styles.message}>
              {confirmMessage}
            </div>

            {confirmOptions.length > 0 && (
              <div className={styles.options}>
                {confirmOptions.map(({ key, label }) => (
                  <label key={key} className={styles.option}>
                    <input
                      type="checkbox"
                      checked={checkedKeys.has(key)}
                      onChange={(e) => {
                        const next = new Set(checkedKeys);
                        if (e.target.checked) next.add(key);
                        else next.delete(key);
                        setCheckedKeys(next);
                      }}
                    />
                    <span>{label}</span>
                  </label>
                ))}
              </div>
            )}

            {onOpenSortRules && (
              <button type="button" className={`btn-text-link ${styles.settingsLink}`} onClick={onOpenSortRules}>
                振り分け設定を開く
              </button>
            )}

            <div
              className="modal-footer"
            >
              <button
                type="button"
                onClick={onCancel}
                className={`btn btn-secondary ${styles.cancelButton}`}
              >
                {cancelLabel}
              </button>
              <button
                type="button"
                onClick={() => onConfirm?.(checkedKeys)}
                className={
                  isDanger
                    ? `btn btn-danger ${styles.dangerButton}`
                    : `btn btn-primary ${styles.confirmButton}`
                }
              >
                {confirmLabel}
              </button>
            </div>
          </div>
        ) : phase === 'processing' ? (
          /* ===== 2. 処理中インジケーター表示 (Processing Phase) ===== */
          <div key="processing" className={styles.phase}>
            <div className={styles.processingIcon}>
              {isAborting ? '⏳' : '⚙️'}
            </div>
            <h2 id="batch-modal-title" className={styles.processingTitle}>
              {title}
            </h2>
            <p className={styles.processingNote}>
              {isAborting
                ? '現在のチャンク処理が終了次第、安全に中断します...'
                : 'ページを閉じずにこのままお待ちください'}
            </p>

            {/* プログレスバー */}
            <div className={styles.progressTrack}>
              <div
                className={isAborting ? `${styles.progressBar} ${styles.aborting}` : styles.progressBar}
                style={{ width: `${percent}%` }}
              />
            </div>

            {/* 進捗数値表示 */}
            <div className={styles.progressCount}>
              <span>
                進捗: <strong>{current}</strong> / {total} 件 ({percent}%)
              </span>
            </div>

            {(movedCount > 0 || skippedCount > 0 || failedCount > 0) && (
              <div className={styles.moveCounts}>
                <span>
                  移動: <strong className={styles.moved}>{movedCount.toLocaleString()}</strong> 件
                </span>
                <span>
                  スキップ: <strong className={styles.skipped}>{skippedCount.toLocaleString()}</strong> 件
                </span>
                {failedCount > 0 && (
                  <span>
                    失敗: <strong className={styles.failed}>{failedCount.toLocaleString()}</strong> 件
                  </span>
                )}
              </div>
            )}

            {/* 中止ボタン */}
            {onAbort && (
              <div>
                <button
                  type="button"
                  onClick={onAbort}
                  disabled={isAborting}
                  className={`btn btn-secondary ${styles.abortButton}`}
                >
                  {isAborting ? '中断中...' : '処理を中止'}
                </button>
              </div>
            )}
          </div>
        ) : (
          /* ===== 3. 処理結果表示 (Completed Phase) ===== */
          <div key="completed" className={styles.phase}>
            <div className={styles.resultHeader}>
              <span className={styles.resultIcon}>
                {failedCount === 0 ? '✅' : failedCount < totalProcessed ? '⚠️' : '❌'}
              </span>
              <h2 id="batch-modal-title" className={styles.resultTitle}>
                {title}
              </h2>
            </div>

            {/* サマリーカード */}
            <div className={styles.summary}>
              <div className={styles.summaryCard}>
                <div className={styles.summaryLabel}>
                  処理件数
                </div>
                <div className={styles.summaryValue}>
                  {totalProcessed}
                </div>
              </div>
              <div className={styles.summaryCard}>
                <div className={styles.summaryLabel}>
                  移動完了
                </div>
                <div className={styles.movedValue}>
                  {movedCount}
                </div>
              </div>
              {(skippedCount > 0 || failedCount === 0) && (
                <div className={styles.summaryCard}>
                  <div className={styles.summaryLabel}>
                    スキップ
                  </div>
                  <div className={styles.skippedValue}>
                    {skippedCount}
                  </div>
                </div>
              )}
              {failedCount > 0 && (
                <div className={styles.summaryCard}>
                  <div className={styles.summaryLabel}>
                    失敗
                  </div>
                  <div className={styles.failedValue}>
                    {failedCount}
                  </div>
                </div>
              )}
            </div>

            {failedCount > 0 && (
              <p className={styles.failureNote}>
                メール一覧で状態を確認してから、もう一度お試しください。
              </p>
            )}

            {/* 内訳リスト */}
            {destinationEntries.length > 0 && (
              <div className={styles.breakdown}>
                <div className={styles.breakdownTitle}>
                  移動先フォルダー別の内訳:
                </div>
                <div className={styles.breakdownList}>
                  {destinationEntries.map(([folder, count]) => (
                    <div
                      key={folder}
                      className={styles.breakdownRow}
                    >
                      <span className={styles.breakdownFolder}>
                        <FolderIcon folderName={folder} role={folderRoleMap.get(folder)} size={15} />
                        {formatFolderDisplayName(folder, folderRoleMap.get(folder))}
                      </span>
                      <span className={styles.breakdownCount}>
                        {count} 件
                      </span>
                    </div>
                  ))}
                </div>
              </div>
            )}

            {/* スキップ理由の内訳 */}
            {skipReasonEntries.length > 0 && (
              <div className={styles.breakdown}>
                <div className={styles.breakdownTitle}>
                  スキップの理由:
                </div>
                <div className={styles.breakdownList}>
                  {skipReasonEntries.map(({ key, label, count }) => (
                    <div key={key} className={styles.breakdownRow}>
                      <span className={styles.breakdownFolder}>{label}</span>
                      <span className={styles.breakdownCount}>{count} 件</span>
                    </div>
                  ))}
                </div>
              </div>
            )}

            <div className="modal-footer">
              <button
                type="button"
                onClick={onClose}
                className={`btn btn-primary ${styles.closeButton}`}
              >
                閉じる
              </button>
            </div>
          </div>
        )}
    </Modal>
  );
}
