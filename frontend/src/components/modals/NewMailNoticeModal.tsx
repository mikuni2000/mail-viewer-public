import React from 'react';
import { NewMailNotice } from '../../types/mail';
import { Modal } from '../common/Modal';
import styles from './NewMailNoticeModal.module.css';

export interface NewMailNoticeModalProps {
  notice: NewMailNotice | null;
  onRefresh: () => void;
  onNavigateFolder?: (targetFolder: string) => void;
  onClose: () => void;
}

export function NewMailNoticeModal({
  notice,
  onRefresh,
  onNavigateFolder,
  onClose,
}: NewMailNoticeModalProps) {
  if (!notice) return null;

  // フォルダー一覧表示（初回・2回目以降共通で folders があれば一覧リストを表示）
  const isInitialList = Boolean(notice.folders && notice.folders.length > 0);

  // 単一の別フォルダーに新着があるかどうか
  const isSingleOtherFolder =
    !notice.hasCurrentFolder &&
    notice.otherFolderCount === 1 &&
    Boolean(notice.firstOtherFolderFullName);

  // メッセージの作成
  let mainText = '';
  let subText = '';

  if (!isInitialList) {
    if (notice.hasCurrentFolder) {
    if (notice.otherFolderCount > 0) {
      mainText = `「${notice.currentFolderDisplayName}」や他のフォルダーに新着メールがあります。`;
    } else {
      mainText = `「${notice.currentFolderDisplayName}」に新着メールがあります。`;
    }
    subText = 'メール一覧を最新の状態に更新しますか？';
  } else if (isSingleOtherFolder) {
    mainText = `「${notice.firstOtherFolderName}」に新着メールがあります。`;
    subText = `「${notice.firstOtherFolderName}」フォルダーへ移動して確認しますか？`;
  } else {
    if (notice.firstOtherFolderName) {
      mainText = `「${notice.firstOtherFolderName}」ほか ${notice.otherFolderCount} 個のフォルダーに新着メールがあります。`;
    } else {
      mainText = `他のフォルダーに新着メールがあります。`;
    }
    subText = 'フォルダー一覧から該当のフォルダーを選択してご確認ください。';
  }
  }

  return (
    <Modal
      isOpen={Boolean(notice)}
      onClose={onClose}
      backdropClassName={styles.backdrop}
      maxWidth="420px"
      dialogClassName={styles.dialog}
      ariaLabelledBy="new-mail-modal-title"
    >
        <button
          type="button"
          className="modal-close-icon-btn"
          onClick={onClose}
          title="閉じる"
          aria-label="閉じる"
        >
          ✕
        </button>

        {/* アイコン & タイトル */}
        <div className={styles.heading}>
          <div className={styles.icon}>
            <svg
              width="26"
              height="26"
              viewBox="0 0 24 24"
              fill="none"
              stroke="var(--accent-color, #2563eb)"
              strokeWidth="2"
              strokeLinecap="round"
              strokeLinejoin="round"
            >
              <path d="M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9" />
              <path d="M10.3 21a1.94 1.94 0 0 0 3.4 0" />
            </svg>
          </div>
          <h2 id="new-mail-modal-title" className={styles.title}>
            新着メールのお知らせ
          </h2>
        </div>

        {/* 本文 */}
        {!isInitialList && (
          <div className={styles.message}>
            <p className={styles.mainText}>
              {mainText}
            </p>
            <p className={styles.subText}>
              {subText}
            </p>
          </div>
        )}

        {/* 初回・2回目以降共通のフォルダー一覧 */}
        {isInitialList && notice.folders && (
          <div className={styles.folderList}>
            {notice.folders.map((folder) => (
              <button
                key={folder.fullName}
                type="button"
                className={`btn-page ${styles.folderButton}`}
                onClick={() => {
                  if (folder.isCurrent) {
                    if (notice.isInitial) {
                      onClose();
                    } else {
                      onRefresh();
                    }
                  } else if (onNavigateFolder) {
                    onNavigateFolder(folder.fullName);
                  } else {
                    onClose();
                  }
                }}
              >
                <span>{folder.displayName}</span>
                {folder.recentCount !== undefined && folder.recentCount > 0 && (
                  <span className={styles.recentCount}>
                    {folder.recentCount}通
                  </span>
                )}
              </button>
            ))}
          </div>
        )}

        {/* アクションボタン（フォルダー一覧以外のフォールバック表示時のみ） */}
        {!isInitialList && (notice.hasCurrentFolder || isSingleOtherFolder) && (
          <div className={styles.actions}>
            {notice.hasCurrentFolder ? (
              <button
                type="button"
                className={`btn btn-primary ${styles.refreshButton}`}
                onClick={onRefresh}
                autoFocus
              >
                更 新
              </button>
            ) : (
              <button
                type="button"
                className={`btn btn-primary ${styles.navigateButton}`}
                onClick={() => {
                  if (notice.firstOtherFolderFullName && onNavigateFolder) {
                    onNavigateFolder(notice.firstOtherFolderFullName);
                  } else {
                    onClose();
                  }
                }}
                autoFocus
              >
                「{notice.firstOtherFolderName}」へ移動
              </button>
            )}
          </div>
        )}
    </Modal>
  );
}
