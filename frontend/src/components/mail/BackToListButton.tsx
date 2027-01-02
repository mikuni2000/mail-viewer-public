import React from 'react';
import { formatFolderDisplayName } from '../../types/mail';
import type { MailViewerState } from '../../hooks/useMailViewer';
import styles from './BackToListButton.module.css';

export interface BackToListButtonProps {
  viewer: MailViewerState;
  className: string;
}

/** 詳細から一覧へ戻るボタン。戻り先のフォルダー名と、一覧にまだ並んでいない新着を示す */
export function BackToListButton({ viewer, className }: BackToListButtonProps) {
  const { currentFolder, folders, newMailNotice } = viewer;
  const folderLabel = formatFolderDisplayName(
    currentFolder,
    folders.find((f) => f.fullName === currentFolder)?.role
  );
  const newCount = newMailNotice && !newMailNotice.isListed ? newMailNotice.count : 0;
  const title = `${folderLabel}へ戻る${newCount > 0 ? `（新着 ${newCount} 件）` : ''}`;

  return (
    <button
      type="button"
      className={`${className} ${styles.button}`}
      onClick={viewer.backToList}
      title={title}
      aria-label={title}
    >
      <span aria-hidden="true">&lt;</span>
      <span className={styles.label}>
        <span className={styles.folder}>{folderLabel}</span>
        <span>へ戻る</span>
      </span>
      {newCount > 0 && <span className="notice-dot" />}
    </button>
  );
}
