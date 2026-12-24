import React, { useState, useEffect, useRef } from 'react';
import { FolderIcon } from '../common/FolderIcon';
import { Modal, ModalCloseButton } from '../common/Modal';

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
        <div className="modal-header" style={{ marginBottom: '16px' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
            <span style={{ display: 'inline-flex', alignItems: 'center', color: 'var(--text-secondary)' }}>
              <FolderIcon folderName="" size={20} />
            </span>
            <h3 id="folder-input-modal-title" className="modal-title">
              {title}
            </h3>
          </div>
          <ModalCloseButton
            onClick={onClose}
            style={{ fontSize: '1.2rem', padding: '4px 8px' }}
          />
        </div>

        {/* フォーム */}
        <form onSubmit={handleSubmit}>
          {!isCreate && (
            <div
              style={{
                fontSize: '0.83rem',
                color: 'var(--text-secondary)',
                marginBottom: '12px',
                wordBreak: 'break-all',
              }}
            >
              変更対象: <strong style={{ color: 'var(--text-primary)' }}>{currentFolder}</strong>
            </div>
          )}

          <div style={{ marginBottom: '16px' }}>
            <label
              htmlFor="folder-name-input"
              style={{
                display: 'block',
                fontSize: '0.85rem',
                fontWeight: 500,
                color: 'var(--text-secondary)',
                marginBottom: '6px',
              }}
            >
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
              style={{
                width: '100%',
                padding: '8px 12px',
                borderRadius: '6px',
                border: '1px solid var(--border-color)',
                backgroundColor: 'var(--bg-card)',
                color: 'var(--text-primary)',
                fontSize: '0.9rem',
                boxSizing: 'border-box',
                outline: 'none',
              }}
            />
          </div>

          {/* エラーメッセージ */}
          {errorMsg && (
            <div
              style={{
                marginBottom: '14px',
                padding: '8px 12px',
                backgroundColor: '#fee2e2',
                color: '#991b1b',
                borderRadius: '6px',
                fontSize: '0.82rem',
                display: 'flex',
                alignItems: 'center',
                gap: '6px',
              }}
            >
              <span>⚠️</span>
              <span>{errorMsg}</span>
            </div>
          )}

          {/* アクションボタン */}
          <div
            style={{
              display: 'flex',
              justifyContent: 'flex-end',
              gap: '10px',
              marginTop: '16px',
            }}
          >
            <button
              type="button"
              className="btn btn-secondary"
              onClick={onClose}
              disabled={loading}
              style={{
                padding: '7px 16px',
                fontSize: '0.85rem',
              }}
            >
              キャンセル
            </button>
            <button
              type="submit"
              className="btn btn-primary"
              disabled={loading || !folderName.trim()}
              style={{
                padding: '7px 20px',
                fontSize: '0.85rem',
                fontWeight: 600,
              }}
            >
              {submitText}
            </button>
          </div>
        </form>
    </Modal>
  );
}
