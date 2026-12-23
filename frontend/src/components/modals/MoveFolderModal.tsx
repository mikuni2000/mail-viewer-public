'use client';

import React, { useState, useEffect, useMemo, useRef } from 'react';
import { FolderInfo, formatFolderDisplayName, isSentOrDraftsFolder } from '../../types/mail';
import { FolderIcon } from '../common/FolderIcon';
import { ChevronDownIcon } from '../common/MailIcons';
import { Modal, ModalCloseButton } from '../common/Modal';

export interface MoveFolderModalProps {
  isOpen: boolean;
  count: number;
  currentFolder: string;
  folders: FolderInfo[];
  onClose: () => void;
  onMove: (targetFolder: string) => void;
}

export function MoveFolderModal({
  isOpen,
  count,
  currentFolder,
  folders,
  onClose,
  onMove,
}: MoveFolderModalProps) {
  // 移動可能フォルダー一覧（現在のフォルダー、メール格納不可フォルダー、および送信済み・下書きフォルダーを除外）
  const availableFolders = useMemo(
    () =>
      folders.filter(
        (f) => f.fullName !== currentFolder && f.holdsMessages && !isSentOrDraftsFolder(f.fullName, f.role)
      ),
    [folders, currentFolder]
  );

  const [selectedFolder, setSelectedFolder] = useState<string>('');
  const [isSelectOpen, setIsSelectOpen] = useState(false);
  const selectWrapperRef = useRef<HTMLDivElement>(null);
  const selectedFolderInfo = availableFolders.find((f) => f.fullName === selectedFolder);

  useEffect(() => {
    if (isOpen && availableFolders.length > 0) {
      setSelectedFolder(availableFolders[0].fullName);
      setIsSelectOpen(false);
    }
  }, [isOpen, availableFolders]);

  // セレクトボックスの外側クリックで閉じる
  useEffect(() => {
    if (!isSelectOpen) return;
    const handleClickOutside = (e: MouseEvent) => {
      if (selectWrapperRef.current && !selectWrapperRef.current.contains(e.target as Node)) {
        setIsSelectOpen(false);
      }
    };
    document.addEventListener('mousedown', handleClickOutside);
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, [isSelectOpen]);

  if (!isOpen) return null;

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (selectedFolder) {
      onMove(selectedFolder);
      onClose();
    }
  };

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      onEscape={() => {
        if (isSelectOpen) {
          setIsSelectOpen(false);
        } else {
          onClose();
        }
      }}
      maxWidth="420px"
      ariaLabelledBy="move-folder-modal-title"
    >
        {/* ヘッダー */}
        <div
          className="modal-header"
          style={{ marginBottom: '16px', paddingBottom: '12px' }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
            <span style={{ display: 'inline-flex', alignItems: 'center', color: 'var(--text-secondary)' }}>
              <FolderIcon folderName="" size={20} />
            </span>
            <h2 id="move-folder-modal-title" className="modal-title">
              メールの移動 ({count}件)
            </h2>
          </div>
          <ModalCloseButton onClick={onClose} title="閉じる" />
        </div>

        {/* フォーム */}
        <form onSubmit={handleSubmit}>
          <div style={{ marginBottom: '18px' }}>
            <label
              htmlFor="target-folder-select"
              style={{
                display: 'block',
                fontSize: '0.85rem',
                fontWeight: 500,
                color: 'var(--text-secondary)',
                marginBottom: '8px',
              }}
            >
              移動先を選択してください:
            </label>
            {availableFolders.length === 0 ? (
              <p style={{ color: 'var(--text-muted)', fontSize: '0.85rem' }}>
                移動可能な別フォルダーがありません。
              </p>
            ) : (
              <div ref={selectWrapperRef} style={{ position: 'relative', width: '100%' }}>
                {/* 選択ボックス風トリガーボタン */}
                {(() => {
                  const selectedHasUnread = (selectedFolderInfo?.unreadCount ?? 0) > 0;
                  const selectedCountSuffix =
                    selectedFolderInfo?.messageCount != null
                      ? selectedHasUnread
                        ? ` (${selectedFolderInfo.unreadCount}/${selectedFolderInfo.messageCount})`
                        : ` (${selectedFolderInfo.messageCount})`
                      : '';
                  return (
                    <button
                      id="target-folder-select"
                      type="button"
                      onClick={() => setIsSelectOpen((prev) => !prev)}
                      style={{
                        width: '100%',
                        minHeight: '40px',
                        padding: '8px 12px',
                        borderRadius: '6px',
                        border: '1px solid var(--border-color)',
                        backgroundColor: 'var(--input-bg)',
                        color: 'var(--text-primary)',
                        fontSize: '0.9rem',
                        outline: 'none',
                        cursor: 'pointer',
                        boxSizing: 'border-box',
                        display: 'flex',
                        alignItems: 'center',
                        gap: '8px',
                        textAlign: 'left',
                      }}
                      aria-haspopup="listbox"
                      aria-expanded={isSelectOpen}
                      autoFocus
                    >
                      <span style={{ display: 'inline-flex', alignItems: 'center', flexShrink: 0 }}>
                        <FolderIcon folderName={selectedFolder} role={selectedFolderInfo?.role} size={18} />
                      </span>
                      <span
                        style={{
                          flex: 1,
                          overflow: 'hidden',
                          textOverflow: 'ellipsis',
                          whiteSpace: 'nowrap',
                          minWidth: 0,
                          fontWeight: selectedHasUnread ? 700 : 400,
                        }}
                      >
                        {formatFolderDisplayName(selectedFolder, selectedFolderInfo?.role)}
                        {selectedCountSuffix && (
                          <span
                            style={{
                              marginLeft: '4px',
                              fontWeight: selectedHasUnread ? 700 : 400,
                              color: 'var(--text-muted)',
                              fontSize: '0.82rem',
                            }}
                          >
                            {selectedCountSuffix.trim()}
                          </span>
                        )}
                      </span>
                      <span
                        style={{
                          marginLeft: 'auto',
                          display: 'inline-flex',
                          alignItems: 'center',
                          justifyContent: 'center',
                          flexShrink: 0,
                          color: 'var(--text-muted)',
                          transition: 'transform 0.15s ease',
                          transform: isSelectOpen ? 'rotate(180deg)' : 'none',
                        }}
                        aria-hidden="true"
                      >
                        <ChevronDownIcon size={10} />
                      </span>
                    </button>
                  );
                })()}

                {/* ドロップダウンメニュー */}
                {isSelectOpen && (
                  <div
                    style={{
                      position: 'absolute',
                      top: 'calc(100% + 4px)',
                      left: 0,
                      width: '100%',
                      maxHeight: '220px',
                      overflowY: 'auto',
                      backgroundColor: 'var(--bg-card)',
                      border: '1px solid var(--border-color)',
                      borderRadius: '6px',
                      boxShadow: '0 10px 25px -5px rgba(0, 0, 0, 0.25)',
                      zIndex: 50,
                      padding: '4px 0',
                      boxSizing: 'border-box',
                    }}
                    role="listbox"
                  >
                    {availableFolders.map((f) => {
                      const isSelected = f.fullName === selectedFolder;
                      const name = formatFolderDisplayName(f.fullName, f.role);
                      const hasUnread = (f.unreadCount ?? 0) > 0;
                      const countSuffix =
                        f.messageCount != null
                          ? hasUnread
                            ? `(${f.unreadCount}/${f.messageCount})`
                            : `(${f.messageCount})`
                          : '';
                      return (
                        <button
                          key={f.fullName}
                          type="button"
                          role="option"
                          className="move-folder-option"
                          aria-selected={isSelected}
                          style={{
                            width: '100%',
                            display: 'flex',
                            alignItems: 'center',
                            gap: '8px',
                            padding: '8px 12px',
                            border: 'none',
                            background: isSelected ? 'var(--bg-active)' : 'transparent',
                            color: isSelected ? 'var(--accent-text)' : 'var(--text-primary)',
                            fontSize: '0.88rem',
                            fontWeight: hasUnread ? 700 : isSelected ? 600 : 400,
                            cursor: 'pointer',
                            textAlign: 'left',
                            boxSizing: 'border-box',
                          }}
                          onClick={() => {
                            setSelectedFolder(f.fullName);
                            setIsSelectOpen(false);
                          }}
                        >
                          <span style={{ display: 'inline-flex', alignItems: 'center', flexShrink: 0 }}>
                            <FolderIcon folderName={f.fullName} role={f.role} size={16} />
                          </span>
                          <span
                            style={{
                              flex: 1,
                              overflow: 'hidden',
                              textOverflow: 'ellipsis',
                              whiteSpace: 'nowrap',
                              minWidth: 0,
                            }}
                          >
                            {name}
                            {countSuffix && (
                              <span
                                style={{
                                  marginLeft: '4px',
                                  fontWeight: hasUnread ? 700 : 400,
                                  color: 'var(--text-muted)',
                                  fontSize: '0.8rem',
                                }}
                              >
                                {countSuffix}
                              </span>
                            )}
                          </span>
                        </button>
                      );
                    })}
                  </div>
                )}
              </div>
            )}
          </div>

          {/* ボタン */}
          <div
            style={{
              display: 'flex',
              justifyContent: 'flex-end',
              gap: '8px',
            }}
          >
            <button
              type="button"
              className="btn btn-secondary"
              onClick={onClose}
              style={{
                padding: '8px 14px',
                fontSize: '0.85rem',
                fontWeight: 500,
                cursor: 'pointer',
              }}
            >
              キャンセル
            </button>
            <button
              type="submit"
              className="btn btn-primary"
              disabled={!selectedFolder || availableFolders.length === 0}
              style={{
                padding: '8px 16px',
                fontSize: '0.85rem',
                fontWeight: 600,
                cursor: !selectedFolder || availableFolders.length === 0 ? 'not-allowed' : 'pointer',
              }}
            >
              移動する
            </button>
          </div>
        </form>
    </Modal>
  );
}
