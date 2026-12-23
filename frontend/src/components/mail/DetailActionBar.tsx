'use client';

import React, { useRef, useState } from 'react';
import { ComposeMode, MailDetail } from '../../types/mail';
import { useMenuDismiss } from '../../hooks/useMenuDismiss';
import { downloadMailAsEml } from '../../utils/mailFormatters';
import { openMailPrintTab } from '../../utils/mailPrint';
import {
  DispatchIcon,
  DownloadIcon,
  MoreVerticalIcon,
  MoveFolderIcon,
  PrintIcon,
  TrashIcon,
} from '../common/MailIcons';
import { FlagIcon } from '../common/StarIcon';

export interface DetailActionMenuProps {
  detail: MailDetail;
  isCurrentFolderDraft: boolean;
  isSentOrDraft: boolean;
  currentFormat: 'html' | 'text';
  hasBothParts?: boolean;
  onChangeFormat?: (format: 'html' | 'text') => void;
  onCompose: (mode: ComposeMode, detail: MailDetail) => void;
  blurOnClick?: boolean;
}

export function DetailActionMenu({
  detail,
  isCurrentFolderDraft,
  isSentOrDraft,
  currentFormat,
  hasBothParts = false,
  onChangeFormat,
  onCompose,
  blurOnClick = false,
}: DetailActionMenuProps) {
  const [isOpen, setIsOpen] = useState(false);
  const menuRef = useRef<HTMLDivElement>(null);

  useMenuDismiss({
    isOpen,
    onClose: () => setIsOpen(false),
    refs: [menuRef],
  });

  return (
    <div
      className="action-menu-container"
      ref={menuRef}
      style={{ position: 'relative', flexShrink: 0 }}
    >
      <button
        type="button"
        className="detail-more-btn"
        onClick={(e) => {
          if (blurOnClick) e.currentTarget.blur();
          setIsOpen((prev) => !prev);
        }}
        title="返信・転送・ダウンロード・印刷メニュー"
        aria-label="その他の操作"
        aria-expanded={isOpen}
      >
        <MoreVerticalIcon size={16} />
      </button>
      {isOpen && (
        <>
          <div
            style={{ position: 'fixed', inset: 0, zIndex: 999 }}
            onClick={() => setIsOpen(false)}
            aria-hidden="true"
          />
          <div
            className="action-menu-dropdown"
            style={{ right: 0, left: 'auto', minWidth: '185px', zIndex: 1000 }}
          >
          {hasBothParts && onChangeFormat && (
            <>
              <div className="mobile-menu-section" style={{ padding: '6px 12px' }}>
                <span className="mobile-menu-section-label">
                  <span>表示形式</span>
                </span>
                <div
                  className="mobile-menu-segment-group"
                  role="group"
                  aria-label="本文表示形式切替"
                >
                  <button
                    type="button"
                    className={`mobile-menu-segment-btn ${currentFormat === 'html' ? 'active' : ''}`}
                    onClick={() => {
                      onChangeFormat('html');
                      setIsOpen(false);
                    }}
                    title="HTML形式で表示"
                  >
                    HTML
                  </button>
                  <button
                    type="button"
                    className={`mobile-menu-segment-btn ${currentFormat === 'text' ? 'active' : ''}`}
                    onClick={() => {
                      onChangeFormat('text');
                      setIsOpen(false);
                    }}
                    title="テキスト形式で表示"
                  >
                    テキスト
                  </button>
                </div>
              </div>
              <div className="action-menu-divider" />
            </>
          )}

          {isCurrentFolderDraft ? (
            <button
              type="button"
              className="action-menu-item"
              onClick={() => {
                setIsOpen(false);
                onCompose('draft', detail);
              }}
            >
              編集
            </button>
          ) : (
            <>
              <button
                type="button"
                className="action-menu-item"
                onClick={() => {
                  setIsOpen(false);
                  onCompose('reply', detail);
                }}
              >
                返信
              </button>
              <button
                type="button"
                className="action-menu-item"
                onClick={() => {
                  setIsOpen(false);
                  onCompose('replyAll', detail);
                }}
              >
                全員に返信
              </button>
              <button
                type="button"
                className="action-menu-item"
                onClick={() => {
                  setIsOpen(false);
                  onCompose('forward', detail);
                }}
              >
                転送
              </button>
            </>
          )}

          <div className="action-menu-divider" />

          <button
            type="button"
            className="action-menu-item"
            onClick={() => {
              setIsOpen(false);
              downloadMailAsEml(detail.uid, detail.folder, detail.subject);
            }}
          >
            <DownloadIcon size={15} style={{ marginRight: '8px', flexShrink: 0 }} />
            eml ダウンロード
          </button>
          <button
            type="button"
            className="action-menu-item"
            onClick={() => {
              setIsOpen(false);
              openMailPrintTab(detail, { format: currentFormat, isSentOrDraft });
            }}
          >
            <PrintIcon size={15} style={{ marginRight: '8px', flexShrink: 0 }} />
            印刷
          </button>
        </div>
        </>
      )}
    </div>
  );
}

export interface DetailActionBarProps {
  selectedUid: number;
  detail: MailDetail | null;
  isSentOrDraft: boolean;
  isTrash: boolean;
  isCurrentFolderDraft: boolean;
  currentFormat: 'html' | 'text';
  hasBothParts?: boolean;
  onChangeFormat?: (format: 'html' | 'text') => void;
  onToggleFlagged?: (detail: MailDetail) => void;
  onDispatch: (uids: number[]) => void;
  onOpenMove: (uid: number) => void;
  onDelete: (uids: number[]) => void;
  onCompose: (mode: ComposeMode, detail: MailDetail) => void;
  blurOnClick?: boolean;
}

export function DetailActionBar({
  selectedUid,
  detail,
  isSentOrDraft,
  isTrash,
  isCurrentFolderDraft,
  currentFormat,
  hasBothParts = false,
  onChangeFormat,
  onToggleFlagged,
  onDispatch,
  onOpenMove,
  onDelete,
  onCompose,
  blurOnClick = false,
}: DetailActionBarProps) {
  return (
    <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
      {!isSentOrDraft && !isTrash && (
        <button
          type="button"
          className="dispatch-btn"
          onClick={(e) => {
            if (blurOnClick) e.currentTarget.blur();
            onDispatch([selectedUid]);
          }}
          title="ルールに基づいて振り分け"
          aria-label="振り分け"
        >
          <DispatchIcon />
        </button>
      )}

      {!isSentOrDraft && (
        <button
          type="button"
          className="move-btn"
          onClick={(e) => {
            if (blurOnClick) e.currentTarget.blur();
            onOpenMove(selectedUid);
          }}
          title="フォルダーへ移動"
          aria-label="フォルダーへ移動"
        >
          <MoveFolderIcon />
        </button>
      )}

      <button
        type="button"
        className="delete-btn"
        onClick={(e) => {
          if (blurOnClick) e.currentTarget.blur();
          onDelete([selectedUid]);
        }}
        title={isTrash ? '完全に削除（元に戻せません）' : 'ごみ箱へ移動'}
        aria-label={isTrash ? '完全に削除' : 'ごみ箱へ移動'}
      >
        <TrashIcon />
      </button>

      {detail && onToggleFlagged && (
        <button
          type="button"
          className={`detail-flag-btn ${detail.flagged ? 'flagged' : ''}`}
          onClick={(e) => {
            if (blurOnClick) e.currentTarget.blur();
            onToggleFlagged(detail);
          }}
          title={detail.flagged ? 'フラグを外す' : 'フラグをつける'}
          aria-label={detail.flagged ? 'フラグを外す' : 'フラグをつける'}
          aria-pressed={Boolean(detail.flagged)}
        >
          <FlagIcon flagged={Boolean(detail.flagged)} size={16} />
        </button>
      )}

      {detail && (
        <DetailActionMenu
          detail={detail}
          isCurrentFolderDraft={isCurrentFolderDraft}
          isSentOrDraft={isSentOrDraft}
          currentFormat={currentFormat}
          hasBothParts={hasBothParts}
          onChangeFormat={onChangeFormat}
          onCompose={onCompose}
          blurOnClick={blurOnClick}
        />
      )}
    </div>
  );
}
