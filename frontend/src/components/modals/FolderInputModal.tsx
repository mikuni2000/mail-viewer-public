import React, { useState, useEffect, useRef } from 'react';
import { FolderIcon } from '../common/FolderIcon';
import { Modal, ModalCloseButton } from '../common/Modal';
import styles from './FolderInputModal.module.css';

export interface FolderInputModalProps {
  isOpen: boolean;
  mode: 'create' | 'rename';
  currentFolder: string;
  onClose: () => void;
  onSubmit: (name: string) => Promise<{ success: boolean; error?: string }>;
}

export function FolderInputModal({
  isOpen,
  mode,
  currentFolder,
  onClose,
  onSubmit,
}: FolderInputModalProps) {
  const [folderName, setFolderName] = useState('');
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState('');
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (isOpen) {
      setFolderName(mode === 'rename' ? currentFolder : '');
      setErrorMsg('');
      setLoading(false);
      setTimeout(() => {
        if (inputRef.current) {
          inputRef.current.focus();
          if (mode === 'rename') {
            inputRef.current.select();
          }
        }
      }, 50);
    }
  }, [isOpen, mode, currentFolder]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = folderName.trim();
    if (!trimmed) {
      setErrorMsg('フォルダー名を入力してください');
      return;
    }
    if (mode === 'rename' && trimmed === currentFolder) {
      onClose();
      return;
    }

    setLoading(true);
    setErrorMsg('');

    try {
      const res = await onSubmit(trimmed);
      if (res.success) {
        onClose();
      } else {
        setErrorMsg(res.error || 'エラーが発生しました');
      }
    } catch (err: unknown) {
      setErrorMsg('通信エラーが発生しました: ' + (err instanceof Error ? err.message : String(err)));
    } finally {
      setLoading(false);
    }
  };

  const isCreate = mode === 'create';
  const title = isCreate ? '新規フォルダー作成' : 'フォルダー名変更';
  const submitText = loading ? (isCreate ? '作成中...' : '変更中...') : (isCreate ? '作成' : '変更');

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      maxWidth="400px"
      ariaLabelledBy="folder-input-modal-title"
    >
        {/* ヘッダー */}
        <div className={`modal-header ${styles.header}`}>
          <div className={styles.heading}>
            <span className={styles.folderIcon}>
              <FolderIcon folderName="" size={20} />
            </span>
            <h3 id="folder-input-modal-title" className="modal-title">
              {title}
            </h3>
          </div>
          <ModalCloseButton onClick={onClose} className={styles.closeButton} />
        </div>

        {/* フォーム */}
        <form onSubmit={handleSubmit}>
          {!isCreate && (
            <div className={styles.target}>
              変更対象: <strong className={styles.targetName}>{currentFolder}</strong>
            </div>
          )}

          <div className={styles.field}>
            <label htmlFor="folder-name-input" className={styles.label}>
              {isCreate ? 'フォルダー名' : '新しいフォルダー名'}
            </label>
            <input
              id="folder-name-input"
              ref={inputRef}
              type="text"
              placeholder={isCreate ? '例: 仕事, ニュース' : '新しい名称を入力'}
              value={folderName}
              onChange={(e) => setFolderName(e.target.value)}
              disabled={loading}
              className={styles.input}
            />
          </div>

          {/* エラーメッセージ */}
          {errorMsg && (
            <div className={styles.error}>
              <span>⚠️</span>
              <span>{errorMsg}</span>
            </div>
          )}

          {/* アクションボタン */}
          <div className={`modal-footer ${styles.footer}`}>
            <button
              type="button"
              className={`btn btn-secondary ${styles.cancelButton}`}
              onClick={onClose}
              disabled={loading}
            >
              キャンセル
            </button>
            <button
              type="submit"
              className={`btn btn-primary ${styles.submitButton}`}
              disabled={loading || !folderName.trim()}
            >
              {submitText}
            </button>
          </div>
        </form>
    </Modal>
  );
}
