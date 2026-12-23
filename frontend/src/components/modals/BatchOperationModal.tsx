'use client';

import React from 'react';
import { FolderInfo, FolderRole, formatFolderDisplayName } from '../../types/mail';
import { FolderIcon } from '../common/FolderIcon';
import { Modal } from '../common/Modal';

export interface BatchOperationModalProps {
  isOpen: boolean;
  phase: 'confirm' | 'processing' | 'completed';
  title: string;
  // 確認情報 (phase === 'confirm')
  confirmMessage?: React.ReactNode;
  confirmLabel?: string;
  cancelLabel?: string;
  isDanger?: boolean;
  onConfirm?: () => void;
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
  destinations?: Record<string, number>;
  folders?: FolderInfo[];
  onClose?: () => void;
}

export function BatchOperationModal({
  isOpen,
  phase,
  title,
  confirmMessage,
  confirmLabel = '実行する',
  cancelLabel = 'キャンセル',
  isDanger = false,
  onConfirm,
  onCancel,
  current = 0,
  total = 0,
  isAborting = false,
  onAbort,
  totalProcessed = 0,
  movedCount = 0,
  skippedCount = 0,
  destinations,
  folders,
  onClose,
}: BatchOperationModalProps) {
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

  return (
    <Modal
      isOpen={isOpen}
      onClose={() => {
        if (phase === 'confirm' && onCancel) onCancel();
        else if (phase === 'completed' && onClose) onClose();
      }}
      closeOnEscape={phase !== 'processing'}
      zIndex={1600}
      backdropStyle={{ backgroundColor: 'rgba(0, 0, 0, 0.65)' }}
      maxWidth="460px"
      dialogStyle={{
        padding: '22px',
        textAlign: phase === 'processing' ? 'center' : 'left',
        transition: 'min-height 0.2s ease',
      }}
      ariaLabelledBy="batch-modal-title"
    >
        {phase === 'confirm' ? (
          /* ===== 1. 事前確認画面 (Confirm Phase) ===== */
          <div key="confirm" style={{ animation: 'fadeIn 0.15s ease-out' }}>
            <div className="modal-header">
              <h2
                id="batch-modal-title"
                style={{
                  fontSize: '1.05rem',
                  fontWeight: 600,
                  margin: 0,
                  color: isDanger ? '#ef4444' : 'var(--text-primary, #1e293b)',
                }}
              >
                {title}
              </h2>
              <button
                type="button"
                onClick={onCancel}
                style={{
                  background: 'transparent',
                  border: 'none',
                  fontSize: '1.1rem',
                  cursor: 'pointer',
                  color: 'var(--text-muted, #94a3b8)',
                  padding: '4px',
                  borderRadius: '4px',
                  lineHeight: 1,
                }}
                aria-label="閉じる"
              >
                ✕
              </button>
            </div>

            <div
              style={{
                fontSize: '0.9rem',
                color: 'var(--text-secondary, #475569)',
                lineHeight: 1.6,
                marginBottom: '20px',
                whiteSpace: 'pre-wrap',
                wordBreak: 'break-word',
              }}
            >
              {confirmMessage}
            </div>

            <div
              style={{
                display: 'flex',
                justifyContent: 'flex-end',
                gap: '10px',
              }}
            >
              <button
                type="button"
                onClick={onCancel}
                className="btn btn-secondary"
                style={{
                  padding: '8px 16px',
                  borderRadius: '6px',
                  fontSize: '0.88rem',
                  cursor: 'pointer',
                }}
              >
                {cancelLabel}
              </button>
              <button
                type="button"
                onClick={onConfirm}
                className={isDanger ? 'btn btn-danger' : 'btn btn-primary'}
                style={{
                  padding: '8px 18px',
                  borderRadius: '6px',
                  fontSize: '0.88rem',
                  fontWeight: 600,
                  cursor: 'pointer',
                  backgroundColor: isDanger ? '#ef4444' : undefined,
                  color: isDanger ? '#ffffff' : undefined,
                  border: isDanger ? 'none' : undefined,
                }}
              >
                {confirmLabel}
              </button>
            </div>
          </div>
        ) : phase === 'processing' ? (
          /* ===== 2. 処理中インジケーター表示 (Processing Phase) ===== */
          <div key="processing" style={{ animation: 'fadeIn 0.15s ease-out' }}>
            <div style={{ fontSize: '1.8rem', marginBottom: '8px' }}>
              {isAborting ? '⏳' : '⚙️'}
            </div>
            <h2
              id="batch-modal-title"
              style={{
                fontSize: '1.1rem',
                fontWeight: 600,
                margin: '0 0 8px 0',
                color: 'var(--text-primary, #1e293b)',
              }}
            >
              {title}
            </h2>
            <p
              style={{
                fontSize: '0.85rem',
                color: 'var(--text-muted, #64748b)',
                margin: '0 0 20px 0',
              }}
            >
              {isAborting
                ? '現在のチャンク処理が終了次第、安全に中断します...'
                : 'ページを閉じずにこのままお待ちください'}
            </p>

            {/* プログレスバー */}
            <div
              style={{
                width: '100%',
                height: '10px',
                backgroundColor: 'var(--bg-secondary, #e2e8f0)',
                borderRadius: '5px',
                overflow: 'hidden',
                marginBottom: '12px',
              }}
            >
              <div
                style={{
                  width: `${percent}%`,
                  height: '100%',
                  backgroundColor: isAborting ? '#f59e0b' : 'var(--primary, #3b82f6)',
                  transition: 'width 0.2s ease-out',
                }}
              />
            </div>

            {/* 進捗数値表示 */}
            <div
              style={{
                display: 'flex',
                justifyContent: 'center',
                fontSize: '0.85rem',
                color: 'var(--text-secondary, #475569)',
                marginBottom: '20px',
              }}
            >
              <span>
                進捗: <strong>{current}</strong> / {total} 件 ({percent}%)
              </span>
            </div>

            {(movedCount > 0 || skippedCount > 0) && (
              <div
                style={{
                  display: 'flex',
                  justifyContent: 'center',
                  gap: '16px',
                  fontSize: '0.82rem',
                  color: 'var(--text-muted, #64748b)',
                  marginTop: '-12px',
                  marginBottom: '20px',
                }}
              >
                <span>
                  移動: <strong style={{ color: '#10b981' }}>{movedCount.toLocaleString()}</strong> 件
                </span>
                <span>
                  スキップ: <strong style={{ color: '#f59e0b' }}>{skippedCount.toLocaleString()}</strong> 件
                </span>
              </div>
            )}

            {/* 中止ボタン */}
            {onAbort && (
              <div>
                <button
                  type="button"
                  onClick={onAbort}
                  disabled={isAborting}
                  className="btn btn-secondary"
                  style={{
                    padding: '8px 20px',
                    borderRadius: '6px',
                    fontSize: '0.88rem',
                    cursor: isAborting ? 'not-allowed' : 'pointer',
                    opacity: isAborting ? 0.6 : 1,
                  }}
                >
                  {isAborting ? '中断中...' : '処理を中止'}
                </button>
              </div>
            )}
          </div>
        ) : (
          /* ===== 3. 処理結果表示 (Completed Phase) ===== */
          <div key="completed" style={{ animation: 'fadeIn 0.15s ease-out' }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: '8px', marginBottom: '16px' }}>
              <span style={{ fontSize: '1.4rem' }}>✅</span>
              <h2
                id="batch-modal-title"
                style={{
                  fontSize: '1.15rem',
                  fontWeight: 600,
                  margin: 0,
                  color: 'var(--text-primary, #1e293b)',
                }}
              >
                {title}
              </h2>
            </div>

            {/* サマリーカード */}
            <div
              style={{
                display: 'grid',
                gridTemplateColumns: 'repeat(3, 1fr)',
                gap: '10px',
                marginBottom: '20px',
              }}
            >
              <div
                style={{
                  backgroundColor: 'var(--input-bg, #f8fafc)',
                  borderRadius: '8px',
                  padding: '12px',
                  textAlign: 'center',
                  border: '1px solid var(--border-color, #e2e8f0)',
                }}
              >
                <div style={{ fontSize: '0.75rem', color: 'var(--text-muted, #64748b)', marginBottom: '4px' }}>
                  処理件数
                </div>
                <div style={{ fontSize: '1.25rem', fontWeight: 700, color: 'var(--text-primary, #1e293b)' }}>
                  {totalProcessed}
                </div>
              </div>
              <div
                style={{
                  backgroundColor: 'var(--input-bg, #f8fafc)',
                  borderRadius: '8px',
                  padding: '12px',
                  textAlign: 'center',
                  border: '1px solid var(--border-color, #e2e8f0)',
                }}
              >
                <div style={{ fontSize: '0.75rem', color: 'var(--text-muted, #64748b)', marginBottom: '4px' }}>
                  移動完了
                </div>
                <div style={{ fontSize: '1.25rem', fontWeight: 700, color: '#10b981' }}>
                  {movedCount}
                </div>
              </div>
              <div
                style={{
                  backgroundColor: 'var(--input-bg, #f8fafc)',
                  borderRadius: '8px',
                  padding: '12px',
                  textAlign: 'center',
                  border: '1px solid var(--border-color, #e2e8f0)',
                }}
              >
                <div style={{ fontSize: '0.75rem', color: 'var(--text-muted, #64748b)', marginBottom: '4px' }}>
                  スキップ
                </div>
                <div style={{ fontSize: '1.25rem', fontWeight: 700, color: 'var(--text-muted, #64748b)' }}>
                  {skippedCount}
                </div>
              </div>
            </div>

            {/* 内訳リスト */}
            {destinationEntries.length > 0 && (
              <div style={{ marginBottom: '20px' }}>
                <div
                  style={{
                    fontSize: '0.85rem',
                    fontWeight: 600,
                    color: 'var(--text-secondary, #475569)',
                    marginBottom: '8px',
                  }}
                >
                  移動先フォルダー別の内訳:
                </div>
                <div
                  style={{
                    backgroundColor: 'var(--input-bg, #f8fafc)',
                    borderRadius: '8px',
                    border: '1px solid var(--border-color, #e2e8f0)',
                    padding: '8px 12px',
                    maxHeight: '160px',
                    overflowY: 'auto',
                  }}
                >
                  {destinationEntries.map(([folder, count]) => (
                    <div
                      key={folder}
                      style={{
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'space-between',
                        padding: '6px 4px',
                        fontSize: '0.88rem',
                        borderBottom: '1px dashed var(--border-color, #e2e8f0)',
                      }}
                    >
                      <span
                        style={{
                          display: 'inline-flex',
                          alignItems: 'center',
                          gap: '6px',
                          color: 'var(--text-primary, #1e293b)',
                          fontWeight: 500,
                        }}
                      >
                        <FolderIcon folderName={folder} role={folderRoleMap.get(folder)} size={15} />
                        {formatFolderDisplayName(folder, folderRoleMap.get(folder))}
                      </span>
                      <span style={{ fontWeight: 600, color: 'var(--primary, #3b82f6)' }}>
                        {count} 件
                      </span>
                    </div>
                  ))}
                </div>
              </div>
            )}

            <div style={{ display: 'flex', justifyContent: 'flex-end' }}>
              <button
                type="button"
                onClick={onClose}
                className="btn btn-primary"
                style={{
                  padding: '8px 22px',
                  borderRadius: '6px',
                  fontSize: '0.88rem',
                  fontWeight: 600,
                  cursor: 'pointer',
                }}
              >
                閉じる
              </button>
            </div>
          </div>
        )}
    </Modal>
  );
}
