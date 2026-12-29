import React, { useEffect, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Modal, ModalCloseButton } from '../common/Modal';
import { debugInfoQuery } from '../../api/queries';
import styles from './AboutModal.module.css';

export interface AboutModalProps {
  isOpen: boolean;
  onClose: () => void;
}

export function AboutModal({ isOpen, onClose }: AboutModalProps) {
  const [copied, setCopied] = useState(false);
  const {
    data: serverInfo = null,
    isFetching: loadingServer,
    error: queryError,
  } = useQuery({ ...debugInfoQuery(), enabled: isOpen });
  const serverError = queryError ? (queryError instanceof Error ? queryError.message : String(queryError)) : '';

  useEffect(() => {
    if (isOpen) setCopied(false);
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
      <div className={styles.section}>
        <div className={styles.sectionTitle}>
          {title}
        </div>
        <div className={styles.table}>
          {entries.map(([key, value]) => (
            <div
              key={key}
              className={styles.row}
            >
              <span className={styles.key}>
                {key}
              </span>
              <span
                className={
                  typeof value === 'string' && (value.startsWith('(未設定') || value.startsWith('(機密'))
                    ? styles.placeholderValue
                    : styles.value
                }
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
      dialogClassName={styles.dialog}
      ariaLabelledBy="about-modal-title"
    >
        {/* ヘッダー */}
        <div className={`modal-header ${styles.header}`}>
          <h2 id="about-modal-title" className="modal-title">
            IMAPメールについて
          </h2>
          <ModalCloseButton onClick={onClose} />
        </div>

        {/* パラメータ一覧 */}
        <div className={styles.body}>
          {loadingServer && (
            <div className={styles.status}>
              ⏳ サーバー設定・環境変数を読み込み中...
            </div>
          )}
          {serverError && (
            <div className={styles.error}>
              サーバー設定の取得に失敗しました: {serverError}
            </div>
          )}
          {renderSection('フロントエンド ビルド情報', {
            バージョン: import.meta.env.VITE_APP_VERSION || '不明',
            ビルド日時: import.meta.env.VITE_BUILD_TIME || '不明',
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
        <div className={`modal-footer ${styles.footer}`}>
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
