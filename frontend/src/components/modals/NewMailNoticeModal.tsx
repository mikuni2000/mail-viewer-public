'use client';

import React from 'react';
import { NewMailNotice } from '../../types/mail';
import { Modal } from '../common/Modal';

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
      backdropStyle={{ backgroundColor: 'rgba(0, 0, 0, 0.45)' }}
      maxWidth="420px"
      dialogStyle={{
        padding: '24px',
        textAlign: 'center',
      }}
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
        <div style={{ marginBottom: '16px' }}>
          <div
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              justifyContent: 'center',
              width: '48px',
              height: '48px',
              borderRadius: '50%',
              backgroundColor: 'var(--accent-soft, rgba(37, 99, 235, 0.1))',
              marginBottom: '12px',
            }}
          >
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
          <h2
            id="new-mail-modal-title"
            style={{
              fontSize: '1.1rem',
              fontWeight: 600,
              margin: 0,
              color: 'var(--text-primary)',
            }}
          >
            新着メールのお知らせ
          </h2>
        </div>

        {/* 本文 */}
        {!isInitialList && (
          <div style={{ marginBottom: '24px', lineHeight: 1.6 }}>
            <p
              style={{
                margin: '0 0 8px 0',
                fontSize: '0.95rem',
                fontWeight: 500,
                color: 'var(--text-primary)',
              }}
            >
              {mainText}
            </p>
            <p
              style={{
                margin: 0,
                fontSize: '0.85rem',
                color: 'var(--text-muted)',
              }}
            >
              {subText}
            </p>
          </div>
        )}

        {/* 初回・2回目以降共通のフォルダー一覧 */}
        {isInitialList && notice.folders && (
          <div
            style={{
              display: 'flex',
              flexDirection: 'column',
              gap: '8px',
              marginBottom: '0',
              maxHeight: '220px',
              overflowY: 'auto',
            }}
          >
            {notice.folders.map((folder) => (
              <button
                key={folder.fullName}
                type="button"
                className="btn-page"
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
                style={{
                  width: '100%',
                  padding: '10px 14px',
                  fontSize: '0.9rem',
                  fontWeight: 500,
                  textAlign: 'left',
                  cursor: 'pointer',
                  borderRadius: '8px',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                }}
              >
                <span>{folder.displayName}</span>
                {folder.recentCount !== undefined && folder.recentCount > 0 && (
                  <span style={{ fontSize: '0.82rem', color: 'var(--text-muted)' }}>
                    {folder.recentCount}通
                  </span>
                )}
              </button>
            ))}
          </div>
        )}

        {/* アクションボタン（フォルダー一覧以外のフォールバック表示時のみ） */}
        {!isInitialList && (notice.hasCurrentFolder || isSingleOtherFolder) && (
          <div
            style={{
              display: 'flex',
              gap: '12px',
              justifyContent: 'center',
            }}
          >
            {notice.hasCurrentFolder ? (
              <button
                type="button"
                className="btn btn-primary"
                onClick={onRefresh}
                autoFocus
                style={{
                  minWidth: '110px',
                  padding: '10px 20px',
                  fontSize: '0.88rem',
                  fontWeight: 600,
                  cursor: 'pointer',
                }}
              >
                更 新
              </button>
            ) : (
              <button
                type="button"
                className="btn btn-primary"
                onClick={() => {
                  if (notice.firstOtherFolderFullName && onNavigateFolder) {
                    onNavigateFolder(notice.firstOtherFolderFullName);
                  } else {
                    onClose();
                  }
                }}
                autoFocus
                style={{
                  minWidth: '130px',
                  padding: '10px 20px',
                  fontSize: '0.88rem',
                  fontWeight: 600,
                  cursor: 'pointer',
                }}
              >
                「{notice.firstOtherFolderName}」へ移動
              </button>
            )}
          </div>
        )}
    </Modal>
  );
}
