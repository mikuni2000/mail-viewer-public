import React, { useState, useEffect, useMemo, useRef } from 'react';
import { canMoveBetweenFolders, FolderInfo, formatFolderDisplayName } from '../../types/mail';
import { FolderIcon } from '../common/FolderIcon';
import { ChevronDownIcon } from '../common/MailIcons';
import { Modal, ModalCloseButton } from '../common/Modal';
import styles from './MoveFolderModal.module.css';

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
  // 移動可能フォルダー一覧（現在のフォルダー、メール格納不可フォルダー、移動不可な特殊フォルダーを除外。ごみ箱からは送信済みへの復元を許可）
  const currentFolderRole = folders.find((f) => f.fullName === currentFolder)?.role;
  const availableFolders = useMemo(
    () =>
      folders.filter(
        (f) => f.fullName !== currentFolder && f.holdsMessages && canMoveBetweenFolders(currentFolderRole, f.role)
      ),
    [folders, currentFolder, currentFolderRole]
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
        <div className={`modal-header ${styles.header}`}>
          <div className={styles.heading}>
            <span className={styles.headingIcon}>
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
          <div className={styles.field}>
            <label htmlFor="target-folder-select" className={styles.label}>
              移動先を選択してください:
            </label>
            {availableFolders.length === 0 ? (
              <p className={styles.empty}>
                移動可能な別フォルダーがありません。
              </p>
            ) : (
              <div ref={selectWrapperRef} className={styles.select}>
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
                      className={selectedHasUnread ? `${styles.trigger} ${styles.unread}` : styles.trigger}
                      aria-haspopup="listbox"
                      aria-expanded={isSelectOpen}
                      autoFocus
                    >
                      <span className={styles.folderIcon}>
                        <FolderIcon folderName={selectedFolder} role={selectedFolderInfo?.role} size={18} />
                      </span>
                      <span className={styles.folderName}>
                        {formatFolderDisplayName(selectedFolder, selectedFolderInfo?.role)}
                        {selectedCountSuffix && (
                          <span className={styles.count}>
                            {selectedCountSuffix.trim()}
                          </span>
                        )}
                      </span>
                      <span
                        className={styles.chevron}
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
                    className={styles.dropdown}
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
                          aria-selected={isSelected}
                          className={hasUnread ? `${styles.option} ${styles.unread}` : styles.option}
                          onClick={() => {
                            setSelectedFolder(f.fullName);
                            setIsSelectOpen(false);
                          }}
                        >
                          <span className={styles.folderIcon}>
                            <FolderIcon folderName={f.fullName} role={f.role} size={16} />
                          </span>
                          <span className={styles.folderName}>
                            {name}
                            {countSuffix && (
                              <span className={styles.count}>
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
          <div className={`modal-footer ${styles.footer}`}>
            <button
              type="button"
              className={`btn btn-secondary ${styles.cancelButton}`}
              onClick={onClose}
            >
              キャンセル
            </button>
            <button
              type="submit"
              className={`btn btn-primary ${styles.submitButton}`}
              disabled={!selectedFolder || availableFolders.length === 0}
            >
              移動する
            </button>
          </div>
        </form>
    </Modal>
  );
}
